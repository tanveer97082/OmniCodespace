package com.omnicodespace.ide.data.updates

import android.content.Context
import android.os.Environment
import com.omnicodespace.ide.security.SecureTokenVault
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

data class AppReleaseUpdate(
    val tagName: String,
    val title: String,
    val notes: String,
    val assetName: String,
    val downloadUrl: String,
    val assetSize: Long,
    val sha256: String?
)

@Singleton
class AppUpdateManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val httpClient: OkHttpClient,
    private val tokenVault: SecureTokenVault
) {
    private val preferences by lazy {
        context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    }

    fun isAutoCheckEnabled(): Boolean =
        preferences.getBoolean(KEY_AUTO_CHECK, false)

    fun setAutoCheckEnabled(enabled: Boolean) {
        preferences.edit().putBoolean(KEY_AUTO_CHECK, enabled).apply()
    }

    suspend fun checkForUpdate(installedVersionName: String): Result<AppReleaseUpdate?> =
        withContext(Dispatchers.IO) {
            try {
                val requestBuilder = Request.Builder()
                    .url(LATEST_RELEASE_URL)
                    .header("Accept", "application/vnd.github+json")
                    .header("X-GitHub-Api-Version", "2022-11-28")
                tokenVault.getGitHubProviderToken()
                    ?.takeIf { it.isNotBlank() }
                    ?.let { requestBuilder.header("Authorization", "Bearer $it") }

                val latest = httpClient.newCall(requestBuilder.get().build()).execute().use { response ->
                    val body = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        error("GitHub Releases request failed (HTTP ${response.code}): $body")
                    }
                    val release = JSONObject(body)
                    val tag = release.optString("tag_name").trim()
                    require(tag.isNotBlank()) { "GitHub release is missing its tag." }
                    if (compareVersions(tag, installedVersionName) <= 0) {
                        return@use null
                    }

                    val assets = release.optJSONArray("assets")
                        ?: error("GitHub release has no downloadable assets.")
                    val apk = (0 until assets.length())
                        .asSequence()
                        .map { assets.getJSONObject(it) }
                        .firstOrNull { it.optString("name").endsWith(".apk", ignoreCase = true) }
                        ?: error("The latest GitHub release does not include an APK asset.")

                    val digest = apk.optString("digest")
                        .takeIf { it.startsWith("sha256:", ignoreCase = true) }
                        ?.substringAfter(':')
                        ?.lowercase()
                    AppReleaseUpdate(
                        tagName = tag,
                        title = release.optString("name").ifBlank { tag },
                        notes = release.optString("body").trim(),
                        assetName = apk.optString("name"),
                        downloadUrl = apk.optString("browser_download_url"),
                        assetSize = apk.optLong("size", -1L),
                        sha256 = digest
                    )
                }
                Result.success(latest)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                Result.failure(error)
            }
        }

    suspend fun downloadUpdate(
        update: AppReleaseUpdate,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            val expectedDigest = update.sha256
                ?: error("This release does not publish a SHA-256 digest; the APK cannot be verified safely.")
            require(expectedDigest.matches(Regex("[a-fA-F0-9]{64}"))) {
                "The release contains an invalid SHA-256 digest."
            }
            require(update.assetSize > 0L) { "The release reports an invalid APK size." }
            require(update.downloadUrl.startsWith("https://")) { "The release APK URL must use HTTPS." }

            val requestBuilder = Request.Builder()
                .url(update.downloadUrl)
                .header("Accept", "application/octet-stream")
            tokenVault.getGitHubProviderToken()
                ?.takeIf { it.isNotBlank() }
                ?.let { requestBuilder.header("Authorization", "Bearer $it") }

            val response = httpClient.newCall(requestBuilder.get().build()).execute()
            response.use {
                if (!it.isSuccessful) error("APK download failed (HTTP ${it.code}).")
                val body = it.body ?: error("GitHub returned an empty APK response.")
                val downloadsDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                    ?: File(context.filesDir, "downloads")
                if (!downloadsDir.exists() && !downloadsDir.mkdirs()) {
                    error("Could not create update download directory.")
                }
                val safeVersion = update.tagName.replace(Regex("[^A-Za-z0-9._-]"), "_")
                val output = File(downloadsDir, "omnicodespace-$safeVersion.apk")
                val partial = File(downloadsDir, "${output.name}.part")
                val digest = MessageDigest.getInstance("SHA-256")
                var downloaded = 0L

                try {
                    body.byteStream().use { input ->
                        FileOutputStream(partial).use { fileOutput ->
                            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                fileOutput.write(buffer, 0, count)
                                digest.update(buffer, 0, count)
                                downloaded += count
                                onProgress(downloaded, update.assetSize)
                            }
                            fileOutput.fd.sync()
                        }
                    }

                    require(downloaded == update.assetSize) {
                        "Downloaded APK size mismatch: expected ${update.assetSize} bytes, got $downloaded."
                    }
                    val actualDigest = digest.digest().joinToString("") { "%02x".format(it) }
                    require(actualDigest.equals(expectedDigest, ignoreCase = true)) {
                        "Downloaded APK SHA-256 does not match the GitHub release digest."
                    }
                    if (output.exists() && !output.delete()) {
                        error("Could not replace the previous downloaded APK.")
                    }
                    if (!partial.renameTo(output)) error("Could not finalize the verified APK download.")
                    onProgress(downloaded, update.assetSize)
                    Result.success(output)
                } catch (error: Exception) {
                    partial.delete()
                    throw error
                }
            }
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            Result.failure(error)
        }
    }

    private fun compareVersions(candidate: String, installed: String): Int {
        val pattern = Regex("^v?(\\d+)(?:\\.(\\d+))?(?:\\.(\\d+))?(?:[-+.]?(.+))?$", RegexOption.IGNORE_CASE)
        val candidateMatch = pattern.matchEntire(candidate.trim())
            ?: error("Unsupported GitHub release version tag: $candidate")
        val installedMatch = pattern.matchEntire(installed.trim())
            ?: error("Unsupported installed app version: $installed")

        for (index in 1..3) {
            val comparison = candidateMatch.groupValues[index].ifBlank { "0" }.toLong()
                .compareTo(installedMatch.groupValues[index].ifBlank { "0" }.toLong())
            if (comparison != 0) return comparison
        }

        val candidateSuffix = candidateMatch.groupValues[4].ifBlank { null }
        val installedSuffix = installedMatch.groupValues[4].ifBlank { null }
        return when {
            candidateSuffix == null && installedSuffix != null -> 1
            candidateSuffix != null && installedSuffix == null -> -1
            candidateSuffix == null && installedSuffix == null -> 0
            else -> candidateSuffix!!.compareTo(installedSuffix!!, ignoreCase = true)
        }
    }

    private companion object {
        const val PREFERENCES_NAME = "app_update_preferences"
        const val KEY_AUTO_CHECK = "auto_check_updates"
        const val LATEST_RELEASE_URL =
            "https://api.github.com/repos/tanveer97082/OmniCodespace/releases/latest"
    }
}
