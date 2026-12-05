#!/usr/bin/env python3
"""
OmniCodespace Phase 3 — Kaggle GPU (T4 x2) / TPU (v5e-8) Uncensored AI Bridge Worker
------------------------------------------------------------------------------------
Runs inside a Kaggle Notebook session:
  1. Auto-detects hardware accelerator (CUDA multi-GPU T4 x2 vs torch_xla TPU v5e-8).
  2. Launches an OpenAI-compatible FastAPI server on port 8000 (vLLM or transformers SSE).
  3. Starts an automated Cloudflare Quick Tunnel (cloudflared) or Ngrok tunnel.
  4. Captures the public https://*.trycloudflare.com URL and pushes it to Supabase
     `user_workspaces` so OmniCodespace Android connects automatically.
"""

import json
import os
import re
import shutil
import subprocess
import sys
import threading
import time
import urllib.request
from typing import Any, Dict, Generator, List, Optional

# Ensure core server packages are available in the Kaggle container
def ensure_packages(pkgs: List[str]) -> None:
    missing = []
    for pkg in pkgs:
        mod_name = pkg.split("==")[0].replace("-", "_")
        try:
            __import__(mod_name)
        except ImportError:
            missing.append(pkg)
    if missing:
        subprocess.check_call([sys.executable, "-m", "pip", "install", "-q", *missing])


ensure_packages(["fastapi", "uvicorn", "requests", "accelerate", "transformers", "bitsandbytes"])

import requests
import uvicorn
from fastapi import FastAPI, HTTPException
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import StreamingResponse
from pydantic import BaseModel

PORT = int(os.environ.get("OMNI_PORT", "8000"))
DEFAULT_GPU_MODEL = os.environ.get(
    "OMNI_MODEL_ID",
    "huihui-ai/Qwen2.5-Coder-32B-Instruct-abliterated",
)
FALLBACK_GPU_MODEL = "Qwen/Qwen2.5-Coder-14B-Instruct"
DEFAULT_TPU_MODEL = os.environ.get("OMNI_TPU_MODEL_ID", "Qwen/Qwen2.5-Coder-14B-Instruct")

SUPABASE_URL = os.environ.get("SUPABASE_URL", "").rstrip("/")
SUPABASE_KEY = os.environ.get("SUPABASE_ANON_KEY", "")
OMNI_USER_ID = os.environ.get("OMNI_USER_ID", "")
OMNI_WORKSPACE_NAME = os.environ.get("OMNI_WORKSPACE_NAME", "local")
NGROK_AUTHTOKEN = os.environ.get("NGROK_AUTHTOKEN", "")


def detect_accelerator() -> Dict[str, Any]:
    info: Dict[str, Any] = {"type": "cpu", "device_count": 1, "names": ["CPU"]}
    try:
        import torch

        if torch.cuda.is_available():
            count = torch.cuda.device_count()
            names = [torch.cuda.get_device_name(i) for i in range(count)]
            return {"type": "cuda", "device_count": count, "names": names}
    except Exception:
        pass

    try:
        import torch_xla.core.xla_model as xm  # type: ignore

        dev = xm.xla_device()
        return {"type": "tpu", "device_count": 8, "names": [str(dev)]}
    except Exception:
        pass

    return info


ACCEL_INFO = detect_accelerator()
ACTIVE_MODEL_ID = (
    DEFAULT_TPU_MODEL if ACCEL_INFO["type"] == "tpu" else DEFAULT_GPU_MODEL
)
ACTIVE_TUNNEL_URL: Optional[str] = None


class InferenceEngine:
    """Unified OpenAI-compatible generator supporting vLLM on CUDA or transformers on CUDA/TPU."""

    def __init__(self, model_id: str, accel: Dict[str, Any]) -> None:
        self.model_id = model_id
        self.accel = accel
        self.backend = "transformers"
        self.model = None
        self.tokenizer = None
        self.vllm_engine = None
        self._load_model()

    def _load_model(self) -> None:
        import torch
        from transformers import AutoModelForCausalLM, AutoTokenizer, BitsAndBytesConfig

        print(f"[OmniBridge] Accelerator: {self.accel}")
        print(f"[OmniBridge] Loading model: {self.model_id}")

        # Prefer vLLM on multi-GPU CUDA when installed
        if self.accel["type"] == "cuda":
            try:
                from vllm import LLM  # type: ignore

                self.vllm_engine = LLM(
                    model=self.model_id,
                    tensor_parallel_size=max(1, self.accel["device_count"]),
                    dtype="float16",
                    trust_remote_code=True,
                    max_model_len=8192,
                )
                self.tokenizer = AutoTokenizer.from_pretrained(
                    self.model_id, trust_remote_code=True
                )
                self.backend = "vllm"
                print("[OmniBridge] Loaded via vLLM tensor-parallel engine.")
                return
            except Exception as err:
                print(f"[OmniBridge] vLLM unavailable ({err}); falling back to Transformers 4-bit.")

        target_model = self.model_id
        try:
            self.tokenizer = AutoTokenizer.from_pretrained(target_model, trust_remote_code=True)
        except Exception:
            print(f"[OmniBridge] Falling back to {FALLBACK_GPU_MODEL}")
            target_model = FALLBACK_GPU_MODEL
            self.model_id = target_model
            self.tokenizer = AutoTokenizer.from_pretrained(target_model, trust_remote_code=True)

        if self.accel["type"] == "cuda":
            bnb_config = BitsAndBytesConfig(
                load_in_4bit=True,
                bnb_4bit_quant_type="nf4",
                bnb_4bit_compute_dtype=torch.float16,
                bnb_4bit_use_double_quant=True,
            )
            self.model = AutoModelForCausalLM.from_pretrained(
                target_model,
                quantization_config=bnb_config,
                device_map="auto",
                trust_remote_code=True,
            )
        elif self.accel["type"] == "tpu":
            import torch_xla.core.xla_model as xm  # type: ignore

            self.model = AutoModelForCausalLM.from_pretrained(
                target_model,
                torch_dtype=torch.bfloat16,
                trust_remote_code=True,
            ).to(xm.xla_device())
        else:
            self.model = AutoModelForCausalLM.from_pretrained(
                target_model,
                torch_dtype=torch.float32,
                trust_remote_code=True,
            )
        self.model.eval()
        print(f"[OmniBridge] Model ready on {self.accel['type']} via transformers.")

    def _format_prompt(self, messages: List[Dict[str, str]]) -> str:
        if hasattr(self.tokenizer, "apply_chat_template"):
            return self.tokenizer.apply_chat_template(
                messages, tokenize=False, add_generation_prompt=True
            )
        return "\n".join(f"{m['role']}: {m['content']}" for m in messages) + "\nassistant:"

    def count_tokens(self, text: str) -> int:
        return len(self.tokenizer.encode(text, add_special_tokens=False))

    def count_prompt_tokens(self, messages: List[Dict[str, str]]) -> int:
        return self.count_tokens(self._format_prompt(messages))

    def stream_tokens(
        self,
        messages: List[Dict[str, str]],
        max_tokens: int = 2048,
        temperature: float = 0.2,
    ) -> Generator[str, None, None]:
        prompt = self._format_prompt(messages)

        if self.backend == "vllm" and self.vllm_engine is not None:
            from vllm import SamplingParams  # type: ignore

            params = SamplingParams(
                temperature=max(0.01, temperature),
                max_tokens=max_tokens,
            )
            outputs = self.vllm_engine.generate([prompt], params)
            text = outputs[0].outputs[0].text
            chunk_size = 16
            for i in range(0, len(text), chunk_size):
                yield text[i : i + chunk_size]
            return

        import torch
        from transformers import TextIteratorStreamer

        inputs = self.tokenizer(prompt, return_tensors="pt")
        device = next(self.model.parameters()).device
        inputs = {k: v.to(device) for k, v in inputs.items()}

        streamer = TextIteratorStreamer(
            self.tokenizer, skip_prompt=True, skip_special_tokens=True
        )
        gen_kwargs = dict(
            **inputs,
            streamer=streamer,
            max_new_tokens=max_tokens,
            do_sample=temperature > 0.05,
            temperature=max(0.05, temperature),
        )
        thread = threading.Thread(target=self.model.generate, kwargs=gen_kwargs, daemon=True)
        thread.start()
        for token_text in streamer:
            if token_text:
                yield token_text


engine: Optional[InferenceEngine] = None
app = FastAPI(title="OmniCodespace Kaggle AI Bridge", version="3.0.0")
app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_methods=["*"],
    allow_headers=["*"],
)


class ChatMessage(BaseModel):
    role: str
    content: str


class ChatCompletionRequest(BaseModel):
    model: Optional[str] = None
    messages: List[ChatMessage]
    max_tokens: int = 2048
    temperature: float = 0.2
    stream: bool = True
    reasoning_effort: Optional[str] = None
    omni_reasoning_mode: Optional[str] = None


class AgentStreamParser:
    """Separates private think spans and structured tool-call events from visible output."""

    OPEN_MARKERS = ("<think>", "<tool_call>")
    CLOSE_THINK = "</think>"
    CLOSE_TOOL = "</tool_call>"
    TOOLS = {"read_file", "edit_file", "search_code", "run_terminal"}

    def __init__(self) -> None:
        self.pending = ""
        self.in_thought = False
        self.thought_started_at = 0.0
        self.event_id = 0

    def feed(self, chunk: str) -> List[Dict[str, Any]]:
        self.pending += chunk
        events: List[Dict[str, Any]] = []
        while self.pending:
            if self.in_thought:
                close_at = self.pending.find(self.CLOSE_THINK)
                if close_at < 0:
                    keep = min(len(self.pending), len(self.CLOSE_THINK) - 1)
                    self.pending = self.pending[-keep:] if keep else ""
                    break
                self.pending = self.pending[close_at + len(self.CLOSE_THINK):]
                self.in_thought = False
                events.append(
                    {
                        "type": "thought_complete",
                        "id": self.event_id,
                        "elapsed_ms": max(0, int((time.monotonic() - self.thought_started_at) * 1000)),
                    }
                )
                continue

            marker_positions = [
                (self.pending.find(marker), marker)
                for marker in self.OPEN_MARKERS
                if self.pending.find(marker) >= 0
            ]
            if marker_positions:
                marker_at, marker = min(marker_positions, key=lambda item: item[0])
                visible = self.pending[:marker_at]
                if visible:
                    events.append({"type": "text", "text": visible})
                self.pending = self.pending[marker_at + len(marker):]
                if marker == "<think>":
                    self.event_id += 1
                    self.in_thought = True
                    self.thought_started_at = time.monotonic()
                    events.append({"type": "thought_start", "id": self.event_id})
                    continue

                close_at = self.pending.find(self.CLOSE_TOOL)
                if close_at < 0:
                    self.pending = "<tool_call>" + self.pending
                    break
                payload = self.pending[:close_at]
                self.pending = self.pending[close_at + len(self.CLOSE_TOOL):]
                try:
                    call = json.loads(payload)
                    name = call.get("name")
                    arguments = call.get("arguments", {})
                    if name not in self.TOOLS or not isinstance(arguments, dict):
                        raise ValueError("Unsupported tool call.")
                    self.event_id += 1
                    events.append(
                        {
                            "type": "tool_call",
                            "id": self.event_id,
                            "name": name,
                            "arguments": arguments,
                        }
                    )
                except (json.JSONDecodeError, AttributeError, ValueError):
                    events.append({"type": "text", "text": "The agent emitted an invalid tool call and it was ignored."})
                continue

            keep = 0
            for marker in self.OPEN_MARKERS:
                for length in range(1, min(len(marker), len(self.pending) + 1)):
                    if self.pending.endswith(marker[:length]):
                        keep = max(keep, length)
            safe_end = len(self.pending) - keep
            if safe_end:
                events.append({"type": "text", "text": self.pending[:safe_end]})
                self.pending = self.pending[safe_end:]
            break
        return events

    def finish(self) -> List[Dict[str, Any]]:
        if self.in_thought or self.pending.startswith("<tool_call>"):
            self.pending = ""
            return []
        text = self.pending
        self.pending = ""
        return [{"type": "text", "text": text}] if text else []


@app.get("/health")
def health() -> Dict[str, Any]:
    return {
        "status": "ok",
        "accelerator": ACCEL_INFO,
        "model": ACTIVE_MODEL_ID,
        "tunnel_url": ACTIVE_TUNNEL_URL,
    }


@app.get("/v1/models")
def list_models() -> Dict[str, Any]:
    return {
        "object": "list",
        "data": [
            {
                "id": ACTIVE_MODEL_ID,
                "object": "model",
                "owned_by": "omnicodespace-kaggle",
            }
        ],
    }


@app.post("/v1/chat/completions")
def chat_completions(req: ChatCompletionRequest):
    if engine is None:
        raise HTTPException(status_code=503, detail="Model is still initializing")

    msgs = [{"role": m.role, "content": m.content} for m in req.messages]
    mode = (req.omni_reasoning_mode or "").upper()
    if mode == "DEEP":
        mode_instruction = (
            "Use deeper internal reasoning for this difficult request. Do not reveal private "
            "chain-of-thought; return a concise conclusion. "
        )
    else:
        mode_instruction = "Prefer a fast, direct response. "
    tool_instruction = (
        "When workspace access is needed, emit a tool request exactly as "
        '<tool_call>{"name":"read_file|edit_file|search_code|run_terminal",'
        '"arguments":{...}}</tool_call>. Allowed arguments are read_file {path}, '
        "edit_file {path, content}, search_code {query}, run_terminal {command}. "
        "Never claim a tool ran before a result is returned."
    )
    system_index = next((i for i, message in enumerate(msgs) if message["role"] == "system"), None)
    if system_index is None:
        msgs.insert(0, {"role": "system", "content": mode_instruction + tool_instruction})
    else:
        msgs[system_index]["content"] += "\n\n" + mode_instruction + tool_instruction

    created = int(time.time())
    completion_id = f"chatcmpl-omni-{created}"
    started_at = time.monotonic()
    prompt_tokens = engine.count_prompt_tokens(msgs)

    if not req.stream:
        parser = AgentStreamParser()
        raw_parts: List[str] = []
        visible_parts: List[str] = []
        for token_text in engine.stream_tokens(
            msgs, max_tokens=req.max_tokens, temperature=req.temperature
        ):
            raw_parts.append(token_text)
            for event in parser.feed(token_text):
                if event["type"] == "text":
                    visible_parts.append(event["text"])
        for event in parser.finish():
            if event["type"] == "text":
                visible_parts.append(event["text"])
        full_text = "".join(visible_parts)
        completion_tokens = engine.count_tokens("".join(raw_parts))
        elapsed_ms = max(1, int((time.monotonic() - started_at) * 1000))
        return {
            "id": completion_id,
            "object": "chat.completion",
            "created": created,
            "model": engine.model_id,
            "choices": [
                {
                    "index": 0,
                    "message": {"role": "assistant", "content": full_text},
                    "finish_reason": "stop",
                }
            ],
            "usage": {
                "prompt_tokens": prompt_tokens,
                "completion_tokens": completion_tokens,
                "total_tokens": prompt_tokens + completion_tokens,
                "elapsed_ms": elapsed_ms,
                "tokens_per_second": round(completion_tokens / (elapsed_ms / 1000), 1),
            },
        }

    def event_stream() -> Generator[str, None, None]:
        parser = AgentStreamParser()
        raw_parts: List[str] = []
        visible_parts: List[str] = []

        def emit(
            delta: Optional[Dict[str, str]] = None,
            event: Optional[Dict[str, Any]] = None,
            final: bool = False,
        ) -> str:
            elapsed_ms = max(1, int((time.monotonic() - started_at) * 1000))
            completion_tokens = engine.count_tokens("".join(raw_parts))
            payload: Dict[str, Any] = {
                "id": completion_id,
                "object": "chat.completion.chunk",
                "created": created,
                "model": engine.model_id,
                "choices": [
                    {
                        "index": 0,
                        "delta": delta or {},
                        "finish_reason": "stop" if final else None,
                    }
                ],
                "omni_telemetry": {
                    "elapsed_ms": elapsed_ms,
                    "prompt_tokens": prompt_tokens,
                    "completion_tokens": completion_tokens,
                    "tokens_per_second": round(completion_tokens / (elapsed_ms / 1000), 1),
                },
            }
            if event is not None:
                payload["omni_event"] = event
            if final:
                payload["usage"] = {
                    "prompt_tokens": prompt_tokens,
                    "completion_tokens": completion_tokens,
                    "total_tokens": prompt_tokens + completion_tokens,
                }
            return f"data: {json.dumps(payload)}\n\n"

        for delta in engine.stream_tokens(
            msgs, max_tokens=req.max_tokens, temperature=req.temperature
        ):
            raw_parts.append(delta)
            for event in parser.feed(delta):
                kind = event["type"]
                if kind == "text":
                    visible_parts.append(event["text"])
                    yield emit(delta={"content": event["text"]})
                else:
                    yield emit(event=event)
        for event in parser.finish():
            if event["type"] == "text":
                visible_parts.append(event["text"])
                yield emit(delta={"content": event["text"]})
        yield emit(final=True)
        yield "data: [DONE]\n\n"

    return StreamingResponse(event_stream(), media_type="text/event-stream")


def push_tunnel_url_to_supabase(tunnel_url: str) -> None:
    if not (SUPABASE_URL and SUPABASE_KEY and OMNI_USER_ID):
        print("[OmniBridge] Supabase env vars not set; skipping automatic tunnel sync.")
        return
    endpoint = f"{SUPABASE_URL}/rest/v1/user_workspaces"
    headers = {
        "apikey": SUPABASE_KEY,
        "Authorization": f"Bearer {SUPABASE_KEY}",
        "Content-Type": "application/json",
        "Prefer": "resolution=merge-duplicates",
    }
    payload = {
        "user_id": OMNI_USER_ID,
        "workspace_name": OMNI_WORKSPACE_NAME,
        "kaggle_tunnel_url": f"{tunnel_url}/v1",
        "kaggle_model_id": ACTIVE_MODEL_ID,
    }
    try:
        resp = requests.post(endpoint, headers=headers, json=payload, timeout=15)
        print(f"[OmniBridge] Synced tunnel URL to Supabase: HTTP {resp.status_code}")
    except Exception as err:
        print(f"[OmniBridge] Supabase tunnel sync warning: {err}")


def start_public_tunnel(port: int) -> None:
    global ACTIVE_TUNNEL_URL

    # Option A: Ngrok if NGROK_AUTHTOKEN is explicitly supplied
    if NGROK_AUTHTOKEN:
        try:
            ensure_packages(["pyngrok"])
            from pyngrok import ngrok  # type: ignore

            ngrok.set_auth_token(NGROK_AUTHTOKEN)
            public_url = ngrok.connect(port, "http").public_url
            ACTIVE_TUNNEL_URL = public_url
            print(f"[OmniBridge] NGROK PUBLIC ENDPOINT: {public_url}/v1", flush=True)
            push_tunnel_url_to_supabase(public_url)
            return
        except Exception as err:
            print(f"[OmniBridge] Ngrok failed ({err}); switching to Cloudflare Quick Tunnel.")

    # Option B: Zero-config Cloudflare Quick Tunnel (cloudflared)
    cloudflared_bin = shutil.which("cloudflared") or "/tmp/cloudflared"
    if not os.path.exists(cloudflared_bin):
        url = "https://github.com/cloudflare/cloudflared/releases/latest/download/cloudflared-linux-amd64"
        urllib.request.urlretrieve(url, cloudflared_bin)
        os.chmod(cloudflared_bin, 0o755)

    proc = subprocess.Popen(
        [cloudflared_bin, "tunnel", "--no-autoupdate", "--url", f"http://127.0.0.1:{port}"],
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        text=True,
    )
    pattern = re.compile(r"(https://[a-z0-9-]+\.trycloudflare\.com)")
    assert proc.stdout is not None
    for line in proc.stdout:
        match = pattern.search(line)
        if match:
            ACTIVE_TUNNEL_URL = match.group(1)
            print(f"[OmniBridge] CLOUDFLARE PUBLIC ENDPOINT: {ACTIVE_TUNNEL_URL}/v1", flush=True)
            push_tunnel_url_to_supabase(ACTIVE_TUNNEL_URL)
            break


if __name__ == "__main__":
    engine = InferenceEngine(ACTIVE_MODEL_ID, ACCEL_INFO)
    threading.Thread(target=start_public_tunnel, args=(PORT,), daemon=True).start()
    uvicorn.run(app, host="0.0.0.0", port=PORT, log_level="info")
