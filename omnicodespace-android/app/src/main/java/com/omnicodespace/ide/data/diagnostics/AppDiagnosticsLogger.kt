package com.omnicodespace.ide.data.diagnostics

import android.content.Context
import android.util.Log
import com.omnicodespace.ide.security.SecretRedactor
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileOutputStream
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AppDiagnosticsLogger @Inject constructor(
    @ApplicationContext
    private val context: Context
) {
    fun record(category: String, message: String, error: Throwable? = null) {
        record(context, category, message, error)
    }

    fun runtimeLogs(): String = readTail(listOf(previousRuntimeFile(context), runtimeFile(context)))

    fun buildAndLspLogs(): String = runtimeLogs()
        .lineSequence()
        .filter { it.contains("\tBUILD\t") || it.contains("\tLSP\t") }
        .joinToString("\n")

    fun crashReports(): List<File> = logDirectory(context)
        .listFiles { file -> file.isFile && file.name.startsWith("crash_") && file.name.endsWith(".log") }
        ?.sortedByDescending(File::lastModified)
        .orEmpty()

    fun readCrashReport(file: File): String {
        val directory = logDirectory(context).canonicalFile
        val report = file.canonicalFile
        require(report.parentFile == directory && report.name.startsWith("crash_") && report.extension == "log") {
            "Invalid crash report path."
        }
        return SecretRedactor.redact(report.readText())
    }

    fun clearRuntimeLogs() {
        synchronized(fileLock) {
            runtimeFile(context).delete()
            previousRuntimeFile(context).delete()
            inMemory.clear()
        }
    }

    fun clearCrashReports() {
        crashReports().forEach { report ->
            if (!report.delete()) Log.w(TAG, "Could not delete crash report ${report.name}")
        }
    }

    fun markCrashReportsViewed() {
        context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_UNSEEN_CRASH, false).apply()
    }

    fun hasUnseenCrashReport(): Boolean =
        context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_UNSEEN_CRASH, false)

    companion object {
        private const val TAG = "OmniDiagnostics"
        private const val RUNTIME_LOG_FILE = "runtime.log"
        private const val MAX_RUNTIME_LOG_BYTES = 2L * 1024L * 1024L
        private const val MAX_RING_ENTRIES = 500
        private const val PREFERENCES_NAME = "app_diagnostics"
        private const val KEY_UNSEEN_CRASH = "unseen_crash_report"
        private val fileLock = Any()
        private val installed = AtomicBoolean(false)
        private val inMemory = ArrayDeque<String>()

        @JvmStatic
        fun record(context: Context, category: String, message: String, error: Throwable? = null) {
            val safeCategory = SecretRedactor.redact(
                category.replace(Regex("[\\r\\n\\t]"), " ").take(32)
            )
            val safeMessage = SecretRedactor.redact(
                message.replace(Regex("[\\r\\n\\t]"), " ").take(2_000)
            )
            val timestamp = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ", Locale.US).format(Date())
            val entry = "$timestamp\t$safeCategory\t$safeMessage"
            val stack = error?.let {
                SecretRedactor.redact(
                    StringWriter().also { writer -> it.printStackTrace(PrintWriter(writer)) }.toString()
                )
            }
            Log.i(TAG, "$safeCategory: $safeMessage")
            synchronized(fileLock) {
                inMemory.addLast(entry)
                while (inMemory.size > MAX_RING_ENTRIES) inMemory.removeFirst()
                try {
                    val file = runtimeFile(context)
                    if (file.length() >= MAX_RUNTIME_LOG_BYTES) {
                        previousRuntimeFile(context).delete()
                        if (!file.renameTo(previousRuntimeFile(context))) {
                            FileOutputStream(file, false).use { it.fd.sync() }
                        }
                    }
                    FileOutputStream(file, true).use { output ->
                        output.write((entry + "\n").toByteArray(Charsets.UTF_8))
                        if (stack != null) {
                            output.write(stack.toByteArray(Charsets.UTF_8))
                            if (!stack.endsWith("\n")) output.write('\n'.code)
                        }
                        output.fd.sync()
                    }
                } catch (writeError: Exception) {
                    Log.e(
                        TAG,
                        "Could not persist diagnostics log entry: " +
                            SecretRedactor.redact(writeError.message.orEmpty())
                    )
                }
            }
        }

        @JvmStatic
        fun installCrashHandler(context: Context) {
            if (!installed.compareAndSet(false, true)) return
            val applicationContext = context.applicationContext
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, error ->
                val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
                val file = File(logDirectory(applicationContext), "crash_$timestamp.log")
                try {
                    if (!file.parentFile!!.exists() && !file.parentFile!!.mkdirs()) {
                        throw java.io.IOException("Could not create crash log directory.")
                    }
                    FileOutputStream(file).use { output ->
                        val rawTrace = StringWriter().also {
                            error.printStackTrace(PrintWriter(it))
                        }.toString()
                        val report = SecretRedactor.redact(
                            "Thread: ${thread.name}\nTimestamp: $timestamp\n\n$rawTrace"
                        )
                        output.write(report.toByteArray(Charsets.UTF_8))
                        output.fd.sync()
                    }
                    applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
                        .edit().putBoolean(KEY_UNSEEN_CRASH, true).commit()
                } catch (writeError: Exception) {
                    Log.e(
                        TAG,
                        "Could not persist uncaught exception: " +
                            SecretRedactor.redact(writeError.message.orEmpty())
                    )
                }
                previous?.uncaughtException(thread, error)
            }
        }

        private fun logDirectory(context: Context): File =
            File(context.filesDir, "logs").apply {
                if (!exists() && !mkdirs() && !isDirectory) {
                    throw IllegalStateException("Could not create application diagnostics directory.")
                }
            }

        private fun runtimeFile(context: Context) = File(logDirectory(context), RUNTIME_LOG_FILE)
        private fun previousRuntimeFile(context: Context) = File(logDirectory(context), "runtime.previous.log")

        private fun readTail(files: List<File>): String {
            val combined = files.filter(File::isFile).joinToString("\n") { file ->
                val contents = SecretRedactor.redact(file.readText())
                if (contents.length > MAX_LOG_VIEW_CHARS) contents.takeLast(MAX_LOG_VIEW_CHARS) else contents
            }
            return if (combined.length > MAX_LOG_VIEW_CHARS) combined.takeLast(MAX_LOG_VIEW_CHARS) else combined
        }

        private const val MAX_LOG_VIEW_CHARS = 512 * 1024
    }
}
