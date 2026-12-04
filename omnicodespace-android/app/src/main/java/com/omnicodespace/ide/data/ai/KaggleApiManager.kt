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
