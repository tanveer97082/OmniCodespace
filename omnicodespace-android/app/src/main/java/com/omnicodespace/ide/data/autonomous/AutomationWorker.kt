package com.omnicodespace.ide.data.autonomous

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.omnicodespace.ide.data.ai.KaggleApiManager
import com.omnicodespace.ide.data.local.LocalWorkspaceManager
import com.omnicodespace.ide.data.lsp.LspDiagnosticManager
import com.omnicodespace.ide.data.shadow.ShadowWorkspaceManager
import com.omnicodespace.ide.security.SecretsVaultManager
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.toList
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

@EntryPoint
@InstallIn(SingletonComponent::class)
interface AutomationWorkerEntryPoint {
    fun kaggleApiManager(): KaggleApiManager
    fun secretsVaultManager(): SecretsVaultManager
    fun localWorkspaceManager(): LocalWorkspaceManager
    fun lspDiagnosticManager(): LspDiagnosticManager
    fun shadowWorkspaceManager(): ShadowWorkspaceManager
    fun autonomousGoalEngine(): AutonomousGoalEngine
    fun okHttpClient(): OkHttpClient
}

/**
 * Phase 5 Background Scheduled & Event-Driven Automation Worker (Android WorkManager + ForegroundService).
 * Supports 3 autonomous background jobs:
 * 1) TASK_KAGGLE_KEEPALIVE — monitors Kaggle GPU/TPU kernel status & reconnects/re-pushes Cloudflare tunnel
 * 2) TASK_SECURITY_AUDIT   — runs workspace dependency, LSP, and exposed-secret audit
 * 3) TASK_TELEGRAM_BRIDGE  — polls optional Telegram Bot API for remote `/task` or `/build` commands and posts results/APKs back
 */
class AutomationWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    private val deps: AutomationWorkerEntryPoint by lazy {
        EntryPointAccessors.fromApplication(applicationContext, AutomationWorkerEntryPoint::class.java)
    }

    override suspend fun doWork(): Result {
        val taskType = inputData.getString(KEY_TASK_TYPE) ?: TASK_KAGGLE_KEEPALIVE
        runCatching { setForeground(createForegroundInfo(taskType)) }

        return when (taskType) {
            TASK_KAGGLE_KEEPALIVE -> runKaggleKeepAlive()
            TASK_SECURITY_AUDIT -> runSecurityAndDependencyAudit()
            TASK_TELEGRAM_BRIDGE -> runTelegramRemoteBridge()
            else -> Result.success()
        }
    }

    private suspend fun runKaggleKeepAlive(): Result {
        val kaggle = deps.kaggleApiManager()
        val statusRes = kaggle.fetchWorkerStatus()
        val status = statusRes.getOrNull()?.status?.lowercase().orEmpty()
        val summary = if (status in listOf("running", "queued")) {
            val tunnel = kaggle.fetchActiveTunnelUrlFromSupabase().getOrNull()?.kaggleTunnelUrl.orEmpty()
            "Kaggle worker healthy ($status). Tunnel: ${tunnel.ifBlank { "awaiting sync" }}"
        } else {
            val pushRes = kaggle.pushAndStartWorker(KaggleApiManager.Accelerator.GPU_T4_X2)
            pushRes.getOrElse { "Kaggle keep-alive skipped: ${it.localizedMessage}" }
        }
        recordAutomationLog(TASK_KAGGLE_KEEPALIVE, summary)
        return Result.success(Data.Builder().putString(KEY_RESULT_SUMMARY, summary).build())
    }

    private suspend fun runSecurityAndDependencyAudit(): Result {
        val root = deps.localWorkspaceManager().localWorkspaceRoot
        val diagnostics = deps.lspDiagnosticManager().analyzeWorkspace(root)

        val secretHits = mutableListOf<String>()
        val secretPatterns = listOf(
            Regex("ghp_[A-Za-z0-9]{20,}"),
            Regex("sk-[A-Za-z0-9]{20,}"),
            Regex("AIza[0-9A-Za-z_-]{35}")
        )
        root.walkTopDown()
            .onEnter { it.name !in setOf(".git", ".gradle", ".omni_shadow", "build", "node_modules") }
            .filter { it.isFile && it.length() < 512_000L }
            .forEach { file ->
                val text = runCatching { file.readText() }.getOrDefault("")
                if (secretPatterns.any { it.containsMatchIn(text) }) {
                    secretHits.add(file.name)
                }
            }

        val summary = "Audit complete: ${diagnostics.size} LSP diagnostics, ${secretHits.size} secret warning(s)."
        recordAutomationLog(TASK_SECURITY_AUDIT, summary)
        return Result.success(Data.Builder().putString(KEY_RESULT_SUMMARY, summary).build())
    }

    private suspend fun runTelegramRemoteBridge(): Result {
        val vault = deps.secretsVaultManager()
        val botToken = vault.getSecret(KEY_TELEGRAM_BOT_TOKEN)
        val allowedChatId = vault.getSecret(KEY_TELEGRAM_CHAT_ID)
        if (botToken.isNullOrBlank() || allowedChatId.isNullOrBlank()) {
            recordAutomationLog(TASK_TELEGRAM_BRIDGE, "Telegram bridge idle (configure TELEGRAM_BOT_TOKEN & TELEGRAM_CHAT_ID in Vault).")
            return Result.success()
        }

        val http = deps.okHttpClient()
        val prefs = applicationContext.getSharedPreferences(PREFS_AUTOMATION, Context.MODE_PRIVATE)
        val lastUpdateId = prefs.getLong("tg_last_update_id", 0L)

        val pollUrl = "https://api.telegram.org/bot$botToken/getUpdates?offset=${lastUpdateId + 1}&timeout=5"
        val updatesRaw = runCatching {
            http.newCall(Request.Builder().url(pollUrl).get().build()).execute().use { it.body?.string().orEmpty() }
        }.getOrDefault("")

        if (updatesRaw.isBlank()) return Result.success()

        val rootJson = runCatching { JSONObject(updatesRaw) }.getOrNull() ?: return Result.success()
        val results = rootJson.optJSONArray("result") ?: return Result.success()

        var maxId = lastUpdateId
        for (i in 0 until results.length()) {
            val item = results.optJSONObject(i) ?: continue
            val updateId = item.optLong("update_id", 0L)
            if (updateId > maxId) maxId = updateId

            val msg = item.optJSONObject("message") ?: continue
            val chatId = msg.optJSONObject("chat")?.optLong("id")?.toString().orEmpty()
            if (chatId != allowedChatId) continue

            val text = msg.optString("text", "").trim()
            if (text.startsWith("/task ", ignoreCase = true)) {
                val objective = text.removePrefix("/task ").trim()
                sendTelegramMessage(http, botToken, chatId, "OmniCodespace Autonomous Engine started: $objective")
                val tunnel = deps.kaggleApiManager().fetchActiveTunnelUrlFromSupabase().getOrNull()?.kaggleTunnelUrl.orEmpty()
                val events = deps.autonomousGoalEngine().executeGoal(
                    AutonomousRunConfig(
                        workspaceRoot = deps.localWorkspaceManager().localWorkspaceRoot,
                        objective = objective,
                        endpointUrl = tunnel.ifBlank { "http://127.0.0.1:8000" }
                    ),
                    terminalSessionManager = null
                ).toList()
                val report = events.joinToString("\n") { "[${it.phase.label}] ${it.status}: ${it.message}" }
                sendTelegramMessage(http, botToken, chatId, report.take(3800))

                // If an APK artifact exists, attach it back to Telegram
                val apk = findBuiltApk(deps.localWorkspaceManager().localWorkspaceRoot)
                if (apk != null && apk.exists()) {
                    sendTelegramDocument(http, botToken, chatId, apk, "Compiled APK for: $objective")
                }
            } else if (text.equals("/status", ignoreCase = true)) {
                sendTelegramMessage(http, botToken, chatId, "OmniCodespace Phase 5 Autonomous Worker is online.")
            }
        }

        prefs.edit().putLong("tg_last_update_id", maxId).apply()
        recordAutomationLog(TASK_TELEGRAM_BRIDGE, "Polled Telegram bridge (last_update_id=$maxId)")
        return Result.success()
    }

    private fun findBuiltApk(workspaceRoot: File): File? =
        workspaceRoot.walkTopDown().firstOrNull { it.isFile && it.extension.equals("apk", ignoreCase = true) }

    private fun sendTelegramMessage(http: OkHttpClient, token: String, chatId: String, text: String) {
        val body = JSONObject().put("chat_id", chatId).put("text", text).toString()
        val req = Request.Builder()
            .url("https://api.telegram.org/bot$token/sendMessage")
            .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        runCatching { http.newCall(req).execute().close() }
    }

    private fun sendTelegramDocument(http: OkHttpClient, token: String, chatId: String, file: File, caption: String) {
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("chat_id", chatId)
            .addFormDataPart("caption", caption)
            .addFormDataPart(
                "document",
                file.name,
                file.asRequestBody("application/vnd.android.package-archive".toMediaType())
            )
            .build()
        val req = Request.Builder()
            .url("https://api.telegram.org/bot$token/sendDocument")
            .post(body)
            .build()
        runCatching { http.newCall(req).execute().close() }
    }

    private fun recordAutomationLog(task: String, summary: String) {
        val prefs = applicationContext.getSharedPreferences(PREFS_AUTOMATION, Context.MODE_PRIVATE)
        prefs.edit().putString("last_log_$task", summary).apply()
    }

    private fun createForegroundInfo(taskType: String): ForegroundInfo {
        val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "OmniCodespace Autonomous Jobs",
                    NotificationManager.IMPORTANCE_LOW
                )
            )
        }
        val notif = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_manage)
            .setContentTitle("OmniCodespace Autonomous Engine")
            .setContentText("Running background automation: $taskType")
            .setOngoing(true)
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notif)
        }
    }

    companion object {
        const val KEY_TASK_TYPE = "task_type"
        const val KEY_RESULT_SUMMARY = "result_summary"
        const val TASK_KAGGLE_KEEPALIVE = "kaggle_keepalive"
        const val TASK_SECURITY_AUDIT = "security_audit"
        const val TASK_TELEGRAM_BRIDGE = "telegram_bridge"

        const val KEY_TELEGRAM_BOT_TOKEN = "TELEGRAM_BOT_TOKEN"
        const val KEY_TELEGRAM_CHAT_ID = "TELEGRAM_CHAT_ID"

        private const val PREFS_AUTOMATION = "omni_phase5_automation"
        private const val CHANNEL_ID = "omni_automation_channel"
        private const val NOTIFICATION_ID = 5050

        fun schedulePeriodicTask(context: Context, taskType: String, intervalMinutes: Long = 15L) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val req = PeriodicWorkRequestBuilder<AutomationWorker>(
                intervalMinutes.coerceAtLeast(15L),
                TimeUnit.MINUTES
            )
                .setConstraints(constraints)
                .setInputData(Data.Builder().putString(KEY_TASK_TYPE, taskType).build())
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "omni_periodic_$taskType",
                ExistingPeriodicWorkPolicy.UPDATE,
                req
            )
        }

        fun runImmediateTask(context: Context, taskType: String) {
            val req = OneTimeWorkRequestBuilder<AutomationWorker>()
                .setInputData(Data.Builder().putString(KEY_TASK_TYPE, taskType).build())
                .build()
            WorkManager.getInstance(context).enqueue(req)
        }

        fun cancelTask(context: Context, taskType: String) {
            WorkManager.getInstance(context).cancelUniqueWork("omni_periodic_$taskType")
        }

        fun readLastLog(context: Context, taskType: String): String {
            val prefs = context.getSharedPreferences(PREFS_AUTOMATION, Context.MODE_PRIVATE)
            return prefs.getString("last_log_$taskType", "Not executed yet").orEmpty()
        }
    }
}
