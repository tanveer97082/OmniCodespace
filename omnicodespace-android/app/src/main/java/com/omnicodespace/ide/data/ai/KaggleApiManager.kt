package com.omnicodespace.ide.data.ai

import android.content.Context
import android.util.Base64
import com.omnicodespace.ide.security.SecretsVaultManager
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class KaggleKernelStatus(
    val status: String = "unknown",
    val failureMessage: String? = null
)

@Serializable
data class SupabaseTunnelLookup(
    @SerialName("kaggle_tunnel_url") val kaggleTunnelUrl: String? = null,
    @SerialName("kaggle_model_id") val kaggleModelId: String? = null
)

/**
 * Android Kaggle REST API v1 Controller.
 * Pushes and monitors assets/kaggle_worker/omni_ai_bridge.py on Kaggle GPU T4 x2 or TPU v5e-8
 * using stored kaggle.json credentials (KAGGLE_USERNAME + KAGGLE_KEY) and auto-discovers
 * the active Cloudflare Quick Tunnel URL from Supabase `user_workspaces`.
 */
@Singleton
class KaggleApiManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val httpClient: OkHttpClient,
    private val secretsVault: SecretsVaultManager,
    private val supabase: SupabaseClient
) {
    private val json = Json { ignoreUnknownKeys = true }

    enum class Accelerator(val apiValue: String, val label: String, val enableGpu: Boolean, val enableTpu: Boolean) {
        GPU_T4_X2("NvidiaTeslaT4", "GPU T4 x2", true, false),
        TPU_V5E_8("TpuV5e8", "TPU v5e-8", false, true)
    }

    private fun basicAuthHeader(): String {
        val user = secretsVault.getSecret(SecretsVaultManager.KEY_KAGGLE_USERNAME)
            ?: error("KAGGLE_USERNAME not set in Secrets Vault.")
        val key = secretsVault.getSecret(SecretsVaultManager.KEY_KAGGLE_KEY)
            ?: error("KAGGLE_KEY not set in Secrets Vault.")
        val raw = "$user:$key"
        return "Basic " + Base64.encodeToString(raw.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
    }

    private fun kernelSlug(username: String): String = "$username/omnicodespace-ai-bridge"
    private fun fineTuneKernelSlug(username: String): String = "$username/omnicodespace-qwen-lora"

    suspend fun pushAndStartWorker(
        accelerator: Accelerator,
        modelId: String = "huihui-ai/Qwen2.5-Coder-32B-Instruct-abliterated"
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val username = secretsVault.getSecret(SecretsVaultManager.KEY_KAGGLE_USERNAME)
                ?: error("Set KAGGLE_USERNAME in Encrypted Secrets Vault first.")
            val authHeader = basicAuthHeader()

            val workerCode = context.assets
                .open("kaggle_worker/omni_ai_bridge.py")
                .bufferedReader()
                .use { it.readText() }

            // Inject non-secret model selection & optional Supabase sync env preamble
            val supaUrl = secretsVault.getSecret(SecretsVaultManager.KEY_SUPABASE_URL).orEmpty()
            val supaKey = secretsVault.getSecret(SecretsVaultManager.KEY_SUPABASE_ANON_KEY).orEmpty()
            val ngrok = secretsVault.getSecret(SecretsVaultManager.KEY_NGROK_TOKEN).orEmpty()
            val userId = supabase.auth.currentUserOrNull()?.id.orEmpty()

            val preamble = buildString {
                appendLine("import os")
                appendLine("os.environ['OMNI_MODEL_ID'] = ${JSONObject.quote(modelId)}")
                if (supaUrl.isNotBlank()) appendLine("os.environ['SUPABASE_URL'] = ${JSONObject.quote(supaUrl)}")
                if (supaKey.isNotBlank()) appendLine("os.environ['SUPABASE_ANON_KEY'] = ${JSONObject.quote(supaKey)}")
                if (userId.isNotBlank()) appendLine("os.environ['OMNI_USER_ID'] = ${JSONObject.quote(userId)}")
                if (ngrok.isNotBlank()) appendLine("os.environ['NGROK_AUTHTOKEN'] = ${JSONObject.quote(ngrok)}")
                appendLine()
            }

            val payload = JSONObject().apply {
                put("slug", kernelSlug(username))
                put("title", "OmniCodespace AI Bridge")
                put("language", "python")
                put("kernelType", "script")
                put("isPrivate", true)
                put("enableGpu", accelerator.enableGpu)
                put("enableTpu", accelerator.enableTpu)
                put("enableInternet", true)
                put("text", preamble + workerCode)
            }.toString()

            val request = Request.Builder()
                .url("https://www.kaggle.com/api/v1/kernels/push")
                .header("Authorization", authHeader)
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            httpClient.newCall(request).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful) {
                    error("Kaggle Push HTTP ${res.code}: $body")
                }
                "Pushed ${kernelSlug(username)} on ${accelerator.label}. Booting container & Cloudflare tunnel..."
            }
        }
    }

    suspend fun pushFineTuneTrainingJob(
        datasetJsonl: String,
        accelerator: Accelerator
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            require(datasetJsonl.isNotBlank()) { "The JSONL fine-tuning dataset is empty." }
            require(datasetJsonl.toByteArray(Charsets.UTF_8).size <= 4 * 1024 * 1024) {
                "The Kaggle kernel payload supports datasets up to 4 MiB. Export a smaller JSONL dataset."
            }
            val username = secretsVault.getSecret(SecretsVaultManager.KEY_KAGGLE_USERNAME)
                ?: error("Set KAGGLE_USERNAME in Encrypted Secrets Vault first.")
            val encodedDataset = Base64.encodeToString(
                datasetJsonl.toByteArray(Charsets.UTF_8),
                Base64.NO_WRAP
            )
            val trainingScript = """
                import base64
                import json
                import subprocess
                import sys

                DATASET_B64 = "$encodedDataset"
                with open("/kaggle/working/accepted-edits.jsonl", "wb") as dataset_file:
                    dataset_file.write(base64.b64decode(DATASET_B64))

                subprocess.check_call([
                    sys.executable, "-m", "pip", "install", "-q",
                    "transformers", "datasets", "peft", "accelerate", "bitsandbytes"
                ])

                import torch
                from datasets import load_dataset
                from peft import LoraConfig, get_peft_model, prepare_model_for_kbit_training
                from transformers import (
                    AutoModelForCausalLM, AutoTokenizer, BitsAndBytesConfig,
                    DataCollatorForLanguageModeling, Trainer, TrainingArguments
                )

                MODEL_ID = "Qwen/Qwen2.5-Coder-32B-Instruct"
                USE_CUDA = torch.cuda.is_available()
                if USE_CUDA:
                    quant_config = BitsAndBytesConfig(
                        load_in_4bit=True,
                        bnb_4bit_quant_type="nf4",
                        bnb_4bit_compute_dtype=torch.float16,
                        bnb_4bit_use_double_quant=True
                    )
                    model = AutoModelForCausalLM.from_pretrained(
                        MODEL_ID, quantization_config=quant_config, device_map="auto"
                    )
                    model = prepare_model_for_kbit_training(model)
                else:
                    model = AutoModelForCausalLM.from_pretrained(
                        MODEL_ID, torch_dtype=torch.bfloat16
                    )

                tokenizer = AutoTokenizer.from_pretrained(MODEL_ID)
                if tokenizer.pad_token is None:
                    tokenizer.pad_token = tokenizer.eos_token
                lora_config = LoraConfig(
                    r=8, lora_alpha=16, lora_dropout=0.05, bias="none",
                    task_type="CAUSAL_LM",
                    target_modules=["q_proj", "k_proj", "v_proj", "o_proj", "gate_proj", "up_proj", "down_proj"]
                )
                model = get_peft_model(model, lora_config)
                dataset = load_dataset("json", data_files="/kaggle/working/accepted-edits.jsonl", split="train")

                def to_text(row):
                    context = json.dumps(row.get("input", {}), ensure_ascii=False)
                    return {"text": "### Instruction\\n" + row.get("instruction", "") + "\\n### Context\\n" + context + "\\n### Response\\n" + row.get("output", "")}

                dataset = dataset.map(to_text)

                def tokenize(row):
                    return tokenizer(row["text"], truncation=True, max_length=1024)

                tokenized = dataset.map(tokenize, remove_columns=dataset.column_names)
                training_args = TrainingArguments(
                    output_dir="/kaggle/working/omni-lora",
                    num_train_epochs=1,
                    per_device_train_batch_size=1,
                    gradient_accumulation_steps=4,
                    learning_rate=2e-4,
                    logging_steps=5,
                    save_strategy="no",
                    report_to="none",
                    fp16=USE_CUDA,
                    bf16=not USE_CUDA
                )
                trainer = Trainer(
                    model=model,
                    args=training_args,
                    train_dataset=tokenized,
                    data_collator=DataCollatorForLanguageModeling(tokenizer, mlm=False)
                )
                trainer.train()
                model.save_pretrained("/kaggle/working/omni-lora-adapter")
                tokenizer.save_pretrained("/kaggle/working/omni-lora-adapter")
                print("LoRA adapter saved to /kaggle/working/omni-lora-adapter")
            """.trimIndent()

            val payload = JSONObject().apply {
                put("slug", fineTuneKernelSlug(username))
                put("title", "OmniCodespace Qwen LoRA Fine-Tuning")
                put("language", "python")
                put("kernelType", "script")
                put("isPrivate", true)
                put("enableGpu", accelerator.enableGpu)
                put("enableTpu", accelerator.enableTpu)
                put("enableInternet", true)
                put("text", trainingScript)
            }.toString()
            val request = Request.Builder()
                .url("https://www.kaggle.com/api/v1/kernels/push")
                .header("Authorization", basicAuthHeader())
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            httpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) error("Kaggle fine-tuning push HTTP ${response.code}: $body")
                "Fine-tuning kernel ${fineTuneKernelSlug(username)} dispatched on ${accelerator.label}."
            }
        }
    }

    suspend fun fetchFineTuneStatus(): Result<KaggleKernelStatus> = withContext(Dispatchers.IO) {
        runCatching {
            val username = secretsVault.getSecret(SecretsVaultManager.KEY_KAGGLE_USERNAME)
                ?: error("KAGGLE_USERNAME missing.")
            val request = Request.Builder()
                .url("https://www.kaggle.com/api/v1/kernels/status?userName=$username&kernelSlug=omnicodespace-qwen-lora")
                .header("Authorization", basicAuthHeader())
                .get()
                .build()
            httpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) error("Kaggle fine-tuning status HTTP ${response.code}: $body")
                json.decodeFromString<KaggleKernelStatus>(body)
            }
        }
    }

    suspend fun fetchWorkerStatus(): Result<KaggleKernelStatus> = withContext(Dispatchers.IO) {
        runCatching {
            val username = secretsVault.getSecret(SecretsVaultManager.KEY_KAGGLE_USERNAME)
                ?: error("KAGGLE_USERNAME missing.")
            val request = Request.Builder()
                .url("https://www.kaggle.com/api/v1/kernels/status?userName=$username&kernelSlug=omnicodespace-ai-bridge")
                .header("Authorization", basicAuthHeader())
                .get()
                .build()

            httpClient.newCall(request).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful) error("Kaggle Status HTTP ${res.code}: $body")
                json.decodeFromString<KaggleKernelStatus>(body)
            }
        }
    }

    /**
     * Reads the automatically pushed Cloudflare Quick Tunnel URL from Supabase `user_workspaces`.
     */
    suspend fun fetchActiveTunnelUrlFromSupabase(): Result<SupabaseTunnelLookup?> =
        withContext(Dispatchers.IO) {
            runCatching {
                val uid = supabase.auth.currentUserOrNull()?.id ?: return@runCatching null
                val rows = supabase.postgrest["user_workspaces"]
                    .select {
                        filter {
                            eq("user_id", uid)
                        }
                    }
                    .decodeList<SupabaseTunnelLookup>()
                rows.firstOrNull { !it.kaggleTunnelUrl.isNullOrBlank() }
            }
        }
}
