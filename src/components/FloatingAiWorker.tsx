import React, { useEffect, useRef, useState } from 'react';
import {
  Check,
  Minus,
  Settings,
  Send,
  Sparkles,
  X,
} from 'lucide-react';
import { WorkspaceFile } from '../types/ide';
import { detectLanguage, tokenizeLine } from '../utils/syntaxHighlight';

export type FloatingAiMode = 'Chat' | 'Write Code' | 'Fix Error' | 'Auto-Run';
export type AiContextScope = '@file' | '@workspace' | '@terminal';

interface CodeSegment {
  type: 'text' | 'code';
  content: string;
  lang?: string;
}

interface ChatMessage {
  id: string;
  role: 'user' | 'assistant';
  mode: FloatingAiMode;
  scope: AiContextScope;
  content: string;
}

interface FloatingAiWorkerProps {
  isOpen: boolean;
  activeFile: WorkspaceFile | null;
  totalFileCount: number;
  onOpenChange: (open: boolean) => void;
  onApplyToEditor: (code: string) => void;
  onRunInTerminal: (command: string) => void;
  pendingTerminalCommand: string | null;
  onAllowTerminalCommand: (alwaysForSession: boolean) => void;
  onDenyTerminalCommand: () => void;
}

const MODES: FloatingAiMode[] = ['Chat', 'Write Code', 'Fix Error', 'Auto-Run'];

function parseMarkdownSegments(text: string): CodeSegment[] {
  const segments: CodeSegment[] = [];
  const regex = /```([a-zA-Z0-9_+-]*)\n([\s\S]*?)```/g;
  let lastIndex = 0;
  let match: RegExpExecArray | null;

  while ((match = regex.exec(text)) !== null) {
    if (match.index > lastIndex) {
      const before = text.slice(lastIndex, match.index).trim();
      if (before) segments.push({ type: 'text', content: before });
    }
    segments.push({
      type: 'code',
      lang: match[1] || 'kotlin',
      content: match[2].trim(),
    });
    lastIndex = regex.lastIndex;
  }

  if (lastIndex < text.length) {
    const rest = text.slice(lastIndex).trim();
    if (rest) segments.push({ type: 'text', content: rest });
  }

  return segments.length > 0 ? segments : [{ type: 'text', content: text }];
}

function mapLangToEditorLanguage(lang?: string) {
  const normalized = (lang || '').toLowerCase();
  if (normalized === 'kt' || normalized === 'kotlin') return 'kotlin' as const;
  if (normalized === 'java') return 'java' as const;
  if (normalized === 'xml' || normalized === 'html') return 'xml' as const;
  if (normalized === 'py' || normalized === 'python') return 'python' as const;
  if (normalized === 'sh' || normalized === 'bash' || normalized === 'shell') return 'shell' as const;
  if (normalized === 'json') return 'json' as const;
  if (normalized === 'sql') return 'sql' as const;
  return detectLanguage(`snippet.${normalized || 'kt'}`);
}

export const FloatingAiWorker: React.FC<FloatingAiWorkerProps> = ({
  isOpen,
  activeFile,
  totalFileCount,
  onOpenChange,
  onApplyToEditor,
  onRunInTerminal,
  pendingTerminalCommand,
  onAllowTerminalCommand,
  onDenyTerminalCommand,
}) => {
  // Draggable Mini-Pill with snap-to-edge behavior
  const [pillPos, setPillPos] = useState<{ x: number; y: number } | null>(null);
  const [snapping, setSnapping] = useState(false);
  const pillDragRef = useRef<{
    startX: number;
    startY: number;
    origX: number;
    origY: number;
    moved: boolean;
  } | null>(null);

  // Draggable & Resizable Floating Window + Half-Screen / Expand Toggle
  const [winRect, setWinRect] = useState({ x: 20, y: 56, width: 390, height: 430 });
  const [showFineTuneConfig, setShowFineTuneConfig] = useState(false);
  const [adapterModelId, setAdapterModelId] = useState('Qwen2.5-Coder-32B');
  const [fineTuneAccelerator, setFineTuneAccelerator] = useState('GPU T4 x2 · QLoRA');
  const [acceptedEdits, setAcceptedEdits] = useState<Array<{ file: string; input: string; output: string }>>([]);
  const dragModeRef = useRef<'move' | 'resize' | null>(null);
  const dragStartRef = useRef({ mx: 0, my: 0, x: 0, y: 0, w: 0, h: 0 });

  // Conversational Chat & Code Writer State
  const [mode, setMode] = useState<FloatingAiMode>('Write Code');
  const [scope, setScope] = useState<AiContextScope>('@file');
  const [input, setInput] = useState('');
  const [streaming, setStreaming] = useState(false);
  const [toast, setToast] = useState<string | null>(null);
  const [messages, setMessages] = useState<ChatMessage[]>([
    {
      id: 'welcome-1',
      role: 'assistant',
      mode: 'Chat',
      scope: '@file',
      content:
        'Connected to Qwen2.5-Coder-32B bridge. Choose a mode below or ask me to write, debug, or execute code.\n\n```kotlin\n// Quick helper ready to apply directly to your active file\nfun verifyOmniRuntime(): String = "OmniCodespace ARM64 Ready"\n```',
    },
  ]);

  const chatScrollRef = useRef<HTMLDivElement | null>(null);

  useEffect(() => {
    if (chatScrollRef.current) {
      chatScrollRef.current.scrollTop = chatScrollRef.current.scrollHeight;
    }
  }, [messages, isOpen]);

  useEffect(() => {
    const handlePointerMove = (e: PointerEvent) => {
      if (pillDragRef.current) {
        const dx = e.clientX - pillDragRef.current.startX;
        const dy = e.clientY - pillDragRef.current.startY;
        if (Math.abs(dx) > 4 || Math.abs(dy) > 4) {
          pillDragRef.current.moved = true;
          setSnapping(false);
          const nextX = Math.max(
            8,
            Math.min(window.innerWidth - 132, pillDragRef.current.origX + dx)
          );
          const nextY = Math.max(
            52,
            Math.min(window.innerHeight - 48, pillDragRef.current.origY + dy)
          );
          setPillPos({ x: nextX, y: nextY });
        }
        return;
      }

      if (!dragModeRef.current) return;
      const dx = e.clientX - dragStartRef.current.mx;
      const dy = e.clientY - dragStartRef.current.my;
      if (dragModeRef.current === 'move') {
        setWinRect((prev) => ({
          ...prev,
          x: Math.max(6, Math.min(window.innerWidth - 180, dragStartRef.current.x + dx)),
          y: Math.max(46, Math.min(window.innerHeight - 100, dragStartRef.current.y + dy)),
        }));
      } else if (dragModeRef.current === 'resize') {
        setWinRect((prev) => ({
          ...prev,
          width: Math.max(295, Math.min(window.innerWidth - 16, dragStartRef.current.w + dx)),
          height: Math.max(280, Math.min(window.innerHeight - 72, dragStartRef.current.h + dy)),
        }));
      }
    };

    const handlePointerUp = () => {
      if (pillDragRef.current) {
        const wasMoved = pillDragRef.current.moved;
        pillDragRef.current = null;
        if (!wasMoved) {
          onOpenChange(true);
        } else {
          // Smooth snap-to-edge behavior so pill never blocks typing
          setSnapping(true);
          setPillPos((prev) => {
            if (!prev) return prev;
            const pillW = 126;
            const snapLeft = prev.x + pillW / 2 < window.innerWidth / 2;
            return {
              x: snapLeft ? 10 : Math.max(10, window.innerWidth - pillW - 10),
              y: prev.y,
            };
          });
        }
      }
      dragModeRef.current = null;
    };

    window.addEventListener('pointermove', handlePointerMove);
    window.addEventListener('pointerup', handlePointerUp);
    return () => {
      window.removeEventListener('pointermove', handlePointerMove);
      window.removeEventListener('pointerup', handlePointerUp);
    };
  }, [onOpenChange]);

  const flashToast = (msg: string) => {
    setToast(msg);
    window.setTimeout(() => setToast(null), 1800);
  };

  const handleSend = () => {
    const text = input.trim();
    if (!text || streaming) return;

    const slashCommand = text.match(/^\/(explain|fix|tests|optimize|commit)\b\s*/i);
    const mention = text.match(/@(workspace|file|terminal)\b/i)?.[0].toLowerCase() as
      | AiContextScope
      | undefined;
    const activeScope = mention ?? scope;
    const slashIntent = slashCommand?.[1].toLowerCase();
    const activeMode: FloatingAiMode = slashIntent
      ? slashIntent === 'fix'
        ? 'Fix Error'
        : slashIntent === 'explain' || slashIntent === 'commit'
          ? 'Chat'
          : 'Write Code'
      : mode;
    const requestText = slashCommand
      ? `${slashIntent}: ${text.slice(slashCommand[0].length).trim()}`
      : text;
    const userMsg: ChatMessage = {
      id: `u-${Date.now()}`,
      role: 'user',
      mode: activeMode,
      scope: activeScope,
      content: text,
    };
    const replyId = `a-${Date.now() + 1}`;
    const fileName = activeFile?.path.split('/').pop() || 'WorkspaceActivity.kt';
    const scopeSummary =
      activeScope === '@workspace'
        ? `whole repo (${totalFileCount} files)`
        : activeScope === '@terminal'
          ? 'terminal context'
          : fileName;

    const replyBody =
      activeMode === 'Auto-Run'
        ? `Executing automated command against ${scopeSummary}:\n\n\`\`\`bash\ngradle assembleDebug && git status\n\`\`\``
        : activeMode === 'Fix Error'
          ? `Analyzed ${scopeSummary} for "${requestText}". Apply the corrected block below:\n\n\`\`\`kotlin\n// Fixed via Qwen2.5-Coder-32B (${activeScope})\nfun resolveDiagnosticFix() {\n    // Verified clean compilation path for ${fileName}\n    println("Diagnostic resolved: ${requestText.replace(/"/g, '\\"')}")\n}\n\`\`\``
          : activeMode === 'Chat'
            ? `Based on ${scopeSummary}: "${text}" can be cleanly structured without extra UI chrome. Example snippet:\n\n\`\`\`kotlin\n// Qwen2.5-Coder-32B recommendation for ${fileName}\nval omniConfig = mapOf("scope" to "${scope}", "status" to "optimized")\n\`\`\``
            : `Generated implementation for ${scopeSummary}:\n\n\`\`\`kotlin\n// [Qwen2.5-Coder-32B · Write Code] ${text}\nclass GeneratedFeatureHandler {\n    fun run(input: String): String = "[OmniCodespace] $input"\n}\n\`\`\``;

    setInput('');
    setStreaming(true);
    setMessages((prev) => [
      ...prev,
      userMsg,
      { id: replyId, role: 'assistant', mode: activeMode, scope: activeScope, content: '' },
    ]);

    let cursor = 0;
    const timer = window.setInterval(() => {
      cursor += 18;
      const chunk = replyBody.slice(0, cursor);
      setMessages((prev) =>
        prev.map((m) => (m.id === replyId ? { ...m, content: chunk } : m))
      );
      if (cursor >= replyBody.length) {
        window.clearInterval(timer);
        setStreaming(false);
        if (activeMode === 'Auto-Run') {
          onRunInTerminal('gradle assembleDebug');
        }
      }
    }, 20);
  };

  return (
    <>
      {/* Draggable Edge-Snapping Mini-Pill [AI Worker ✦] */}
      {!isOpen && (
        <button
          type="button"
          onPointerDown={(e) => {
            const rect = e.currentTarget.getBoundingClientRect();
            pillDragRef.current = {
              startX: e.clientX,
              startY: e.clientY,
              origX: rect.left,
              origY: rect.top,
              moved: false,
            };
          }}
          style={
            pillPos
              ? {
                  left: `${pillPos.x}px`,
                  top: `${pillPos.y}px`,
                  transition: snapping ? 'left 180ms ease-out' : 'none',
                }
              : { right: '10px', bottom: '18px' }
          }
          className="fixed z-40 h-9 px-3 bg-[#000000] border border-[#FFFFFF] text-[#FFFFFF] font-mono text-xs font-bold flex items-center gap-1.5 shadow-2xl cursor-grab active:cursor-grabbing hover:bg-[#121212] select-none"
          title="Drag (snaps to screen edge) or tap to open Floating AI Chat & Code Writer"
        >
          <span>AI Worker</span>
          <Sparkles className="w-3.5 h-3.5 text-[#DCDCAA]" />
        </button>
      )}

      {/* Optimized Floating AI Chat & Code Writer Window */}
      {isOpen && (
        <div
          style={{
            left: `${winRect.x}px`,
            top: `${winRect.y}px`,
            width: `${winRect.width}px`,
            height: `${winRect.height}px`,
          }}
          className="fixed z-40 bg-[#000000] border border-[#FFFFFF] shadow-2xl flex flex-col overflow-hidden font-mono"
        >
          {/* Minimal model, fine-tuning, minimize, and close controls */}
          <div
            onPointerDown={(e) => {
              dragModeRef.current = 'move';
              dragStartRef.current = {
                mx: e.clientX,
                my: e.clientY,
                x: winRect.x,
                y: winRect.y,
                w: winRect.width,
                h: winRect.height,
              };
            }}
            className="flex items-center justify-between h-9 px-2.5 bg-[#121212] border-b border-[#2A2A2A] cursor-move select-none shrink-0"
          >
            <div className="flex items-center gap-1.5 min-w-0">
              <span className="text-[11px] font-bold text-[#FFFFFF] truncate">
                Qwen2.5-Coder-32B
              </span>
            </div>

            <div
              className="flex items-center gap-1 shrink-0"
              onPointerDown={(e) => e.stopPropagation()}
            >
              <button
                type="button"
                title="Fine-Tune / LoRA Config"
                aria-label="Fine-Tune / LoRA Config"
                onClick={() => setShowFineTuneConfig((value) => !value)}
                className="w-6 h-6 flex items-center justify-center border border-[#2A2A2A] hover:border-[#FFFFFF] text-[#CCCCCC] hover:text-[#FFFFFF]"
              >
                <Settings className="w-3 h-3" />
              </button>
              <button
                type="button"
                title="Minimize to Pill"
                aria-label="Minimize AI Worker"
                onClick={() => onOpenChange(false)}
                className="w-6 h-6 flex items-center justify-center border border-[#2A2A2A] hover:border-[#FFFFFF] text-[#CCCCCC] hover:text-[#FFFFFF]"
              >
                <Minus className="w-3 h-3" />
              </button>
              <button
                type="button"
                title="Close"
                aria-label="Close AI Worker"
                onClick={() => onOpenChange(false)}
                className="w-6 h-6 flex items-center justify-center border border-[#2A2A2A] hover:border-[#FFFFFF] text-[#CCCCCC] hover:text-[#FFFFFF]"
              >
                <X className="w-3 h-3" />
              </button>
            </div>
          </div>

          {showFineTuneConfig && (
            <div className="absolute inset-0 z-30 flex flex-col gap-3 bg-[#000000] p-3 text-xs">
              <div className="flex items-center justify-between border-b border-[#2A2A2A] pb-2">
                <span className="font-bold text-[#FFFFFF]">Fine-Tune / LoRA Config</span>
                <button
                  type="button"
                  aria-label="Close fine-tuning configuration"
                  onClick={() => setShowFineTuneConfig(false)}
                  className="w-6 h-6 border border-[#2A2A2A] text-[#FFFFFF]"
                >
                  <X className="w-3 h-3 mx-auto" />
                </button>
              </div>
              <label className="flex flex-col gap-1 text-[#AAAAAA]">
                Adapter model ID
                <input
                  value={adapterModelId}
                  onChange={(event) => setAdapterModelId(event.target.value)}
                  className="h-8 border border-[#2A2A2A] bg-[#000000] px-2 text-[#FFFFFF] outline-none focus:border-[#FFFFFF]"
                />
              </label>
              <label className="flex flex-col gap-1 text-[#AAAAAA]">
                Kaggle accelerator
                <select
                  value={fineTuneAccelerator}
                  onChange={(event) => setFineTuneAccelerator(event.target.value)}
                  className="h-8 border border-[#2A2A2A] bg-[#000000] px-2 text-[#FFFFFF] outline-none focus:border-[#FFFFFF]"
                >
                  <option>GPU T4 x2 · QLoRA</option>
                  <option>TPU v5e-8 · LoRA</option>
                </select>
              </label>
              <button
                type="button"
                onClick={() => {
                  if (acceptedEdits.length === 0) {
                    flashToast('Accept an edit before exporting a dataset');
                    return;
                  }
                  const jsonl = acceptedEdits
                    .map((edit) =>
                      JSON.stringify({
                        instruction: `Apply the accepted coding change in ${edit.file}`,
                        input: edit.input,
                        output: edit.output,
                      }),
                    )
                    .join('\n');
                  const url = URL.createObjectURL(
                    new Blob([jsonl], { type: 'application/jsonl' }),
                  );
                  const anchor = document.createElement('a');
                  anchor.href = url;
                  anchor.download = 'omnicodespace-finetune.jsonl';
                  anchor.click();
                  URL.revokeObjectURL(url);
                  flashToast(`Exported ${acceptedEdits.length} accepted edits`);
                }}
                className="h-8 border border-[#FFFFFF] bg-[#FFFFFF] font-bold text-[#000000]"
              >
                Export accepted edits as JSONL ({acceptedEdits.length})
              </button>
              <p className="text-[10px] leading-relaxed text-[#888888]">
                Use the exported dataset with a connected Kaggle worker to launch LoRA / QLoRA
                training. This web preview does not dispatch training jobs.
              </p>
            </div>
          )}

          {/* Quick Mode Chips: Chat | Write Code | Fix Error | Auto-Run */}
          <div className="flex items-center justify-between gap-1.5 px-2.5 py-1.5 border-b border-[#2A2A2A] bg-[#000000] shrink-0 overflow-x-auto no-scrollbar">
            <div className="flex items-center gap-1 shrink-0">
              {MODES.map((m) => (
                <button
                  key={m}
                  type="button"
                  onClick={() => setMode(m)}
                  className={`h-6 px-2 text-[10px] border transition-colors shrink-0 ${
                    mode === m
                      ? 'bg-[#FFFFFF] text-[#000000] border-[#FFFFFF] font-bold'
                      : 'bg-[#121212] text-[#CCCCCC] border-[#2A2A2A] hover:border-[#FFFFFF]'
                  }`}
                >
                  {m}
                </button>
              ))}
            </div>
            {toast && (
              <span className="text-[10px] text-[#4EC9B0] shrink-0">{toast}</span>
            )}
          </div>

          {/* Conversational Chat Stream with Syntax-Highlighted Code Blocks */}
          <div
            ref={chatScrollRef}
            className="flex-1 overflow-y-auto p-2.5 space-y-2.5 bg-[#000000] text-[11px]"
          >
            {messages.map((msg) => {
              const segments = parseMarkdownSegments(msg.content);
              return (
                <div
                  key={msg.id}
                  className={`p-2 border ${
                    msg.role === 'user'
                      ? 'bg-[#121212] border-[#2A2A2A] ml-5'
                      : 'bg-[#080808] border-[#2A2A2A] mr-2'
                  }`}
                >
                  <div className="flex items-center justify-between text-[9px] uppercase text-[#777777] mb-1">
                    <span>
                      {msg.role === 'user' ? 'You' : 'AI Worker'} · {msg.mode}
                    </span>
                    <span>{msg.scope}</span>
                  </div>

                  <div className="space-y-2">
                    {segments.map((seg, sIdx) => {
                      if (seg.type === 'text') {
                        return (
                          <p
                            key={sIdx}
                            className="text-[#E0E0E0] whitespace-pre-wrap leading-relaxed"
                          >
                            {seg.content}
                          </p>
                        );
                      }
                      const syntaxLang = mapLangToEditorLanguage(seg.lang);
                      const codeLines = seg.content.split('\n');
                      return (
                        <div
                          key={sIdx}
                          className="border border-[#2A2A2A] bg-[#000000] overflow-hidden"
                        >
                          <div className="flex items-center justify-between px-2 py-1 bg-[#121212] border-b border-[#2A2A2A] text-[9px] text-[#888888]">
                            <span>{seg.lang || 'code'}</span>
                            <div className="flex items-center gap-1">
                              <button
                                type="button"
                                onClick={() => {
                                  setAcceptedEdits((edits) => [
                                    ...edits,
                                    {
                                      file: activeFile?.path ?? 'workspace',
                                      input: activeFile?.content ?? '',
                                      output: seg.content,
                                    },
                                  ]);
                                  onApplyToEditor(seg.content);
                                  flashToast('Accepted');
                                }}
                                className="h-5 px-2 bg-[#FFFFFF] text-[#000000] font-bold"
                              >
                                Accept
                              </button>
                              <button
                                type="button"
                                onClick={() => flashToast('Suggestion rejected')}
                                className="h-5 px-2 border border-[#2A2A2A] text-[#FFFFFF]"
                              >
                                Reject
                              </button>
                            </div>
                          </div>
                          <div className="p-2 overflow-x-auto text-[11px] leading-[17px]">
                            {codeLines.map((cl, lIdx) => (
                              <div key={lIdx} className="whitespace-pre text-[#FFFFFF]">
                                <span className="mr-2 text-[#AAAAAA]">+</span>
                                {tokenizeLine(cl, syntaxLang).map((tok, tIdx) => (
                                  <span key={tIdx} style={{ color: tok.color }}>
                                    {tok.text}
                                  </span>
                                ))}
                              </div>
                            ))}
                          </div>
                        </div>
                      );
                    })}
                    {pendingTerminalCommand && (
                      <div className="p-2.5 border border-[#FFFFFF] bg-[#000000] text-[10px]">
                        <div className="font-bold text-[#FFFFFF]">Terminal command approval</div>
                        <pre className="mt-1 whitespace-pre-wrap break-all text-[#CCCCCC]">{pendingTerminalCommand}</pre>
                        <div className="flex flex-wrap gap-1.5 mt-2">
                          <button type="button" onClick={() => onAllowTerminalCommand(false)} className="px-2 py-1 bg-[#FFFFFF] text-[#000000] font-bold">Allow &amp; Run</button>
                          <button type="button" onClick={() => onAllowTerminalCommand(true)} className="px-2 py-1 border border-[#FFFFFF] text-[#FFFFFF]">Allow Always for Session</button>
                          <button type="button" onClick={onDenyTerminalCommand} className="px-2 py-1 border border-[#2A2A2A] text-[#FFFFFF]">Deny</button>
                        </div>
                      </div>
                    )}
                  </div>
                </div>
              );
            })}
          </div>

          {/* Sticky Bottom Chat Input Box + Context Mentions + Send */}
          <div className="relative p-2 bg-[#121212] border-t border-[#2A2A2A] space-y-1.5 shrink-0">
            <div className="flex items-center justify-between gap-2">
              <div className="flex items-center gap-1">
                {(['@workspace', '@file', '@terminal'] as AiContextScope[]).map((sc) => (
                  <button
                    key={sc}
                    type="button"
                    onClick={() => setScope(sc)}
                    className={`h-5 px-1.5 text-[10px] border ${
                      scope === sc
                        ? 'bg-[#FFFFFF] text-[#000000] border-[#FFFFFF] font-bold'
                        : 'bg-[#000000] text-[#9A9A9A] border-[#2A2A2A] hover:border-[#FFFFFF]'
                    }`}
                  >
                    {sc}
                  </button>
                ))}
              </div>
              <span className="text-[10px] text-[#777777] truncate">
                {scope === '@file'
                  ? activeFile?.path.split('/').pop() || 'No file'
                  : scope === '@workspace'
                    ? `${totalFileCount} files indexed`
                    : 'TerminalSessionManager'}
              </span>
            </div>

            <div className="flex items-center gap-1.5">
              <input
                type="text"
                value={input}
                onChange={(e) => setInput(e.target.value)}
                onKeyDown={(e) => {
                  if (e.key === 'Enter') {
                    e.preventDefault();
                    handleSend();
                  }
                }}
                placeholder="Ask Copilot… or /explain /fix /tests /optimize /commit"
                className="flex-1 h-8 px-2 bg-[#000000] border border-[#2A2A2A] focus:border-[#FFFFFF] text-xs text-[#FFFFFF] placeholder:text-[#666666] outline-none"
              />
              <button
                type="button"
                onClick={handleSend}
                disabled={streaming || !input.trim()}
                className="h-8 px-3 bg-[#FFFFFF] text-[#000000] text-xs font-bold flex items-center gap-1 disabled:opacity-40 shrink-0"
              >
                <Send className="w-3 h-3" />
                <span>Send</span>
              </button>

              <div
                onPointerDown={(e) => {
                  e.stopPropagation();
                  dragModeRef.current = 'resize';
                  dragStartRef.current = {
                    mx: e.clientX,
                    my: e.clientY,
                    x: winRect.x,
                    y: winRect.y,
                    w: winRect.width,
                    h: winRect.height,
                  };
                }}
                title="Drag to resize"
                className="w-4 h-8 cursor-nwse-resize flex items-end justify-end text-[#777777] hover:text-[#FFFFFF] shrink-0"
              >
                <Check className="w-2.5 h-2.5 rotate-45 opacity-60" />
              </div>
            </div>
          </div>
        </div>
      )}
    </>
  );
};
