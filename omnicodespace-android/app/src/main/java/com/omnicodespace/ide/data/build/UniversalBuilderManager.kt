package com.omnicodespace.ide.data.build

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.omnicodespace.ide.terminal.TerminalSessionManager
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class ProjectBuildProfile(
    val detectedStackLabel: String,
    val primaryTarget: BuildTargetType
)

data class UniversalBuildResult(
    val target: BuildTargetType,
    val command: String,
    val success: Boolean,
    val outputLog: String,
    val artifactFile: File?,
    val exportedDownloadsPath: String?
)

@Singleton
class UniversalBuilderManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    fun detectProject(workspaceRoot: File): ProjectBuildProfile {
        return when {
            File(workspaceRoot, "build.gradle.kts").isFile ||
                File(workspaceRoot, "build.gradle").isFile ->
                ProjectBuildProfile("Android / Gradle", BuildTargetType.ANDROID_APK_DEBUG)

            File(workspaceRoot, "package.json").isFile ->
                ProjectBuildProfile("Web / Node.js", BuildTargetType.WEB_STATIC_BUNDLE)

            File(workspaceRoot, "setup.py").isFile ||
                File(workspaceRoot, "pyproject.toml").isFile ->
                ProjectBuildProfile("Python", BuildTargetType.PYTHON_WHEEL_PACKAGE)

            else -> ProjectBuildProfile("Generic", BuildTargetType.WEB_STATIC_BUNDLE)
        }
    }

    fun runBuild(
        workspaceRoot: File,
        target: BuildTargetType,
        keystorePath: String,
        keystorePassword: String,
        keyAlias: String,
        buildAab: Boolean,
        terminalSessionManager: TerminalSessionManager?
    ): UniversalBuildResult {
        val command = when (target) {
            BuildTargetType.ANDROID_APK_DEBUG -> "./gradlew assembleDebug"
            BuildTargetType.ANDROID_APK_RELEASE -> "./gradlew assembleRelease"
            BuildTargetType.WEB_STATIC_BUNDLE -> "./gradlew assembleDebug"
            BuildTargetType.LINUX_ARM64_BINARY -> "./gradlew assembleDebug"
            BuildTargetType.PYTHON_WHEEL_PACKAGE -> "./gradlew assembleDebug"
        }

        val process = try {
            val executable = if (File(workspaceRoot, "gradlew").isFile) {
                listOf("./gradlew")
            } else {
                listOf("gradle")
            }
            val task = command.substringAfter(' ').split(' ')
            ProcessBuilder(executable + task)
                .directory(workspaceRoot)
                .redirectErrorStream(true)
                .start()
        } catch (error: Exception) {
            return UniversalBuildResult(
                target,
                command,
                false,
                error.localizedMessage ?: "Unable to start build",
                null,
                null
            )
        }

        val output = process.inputStream.bufferedReader().use { it.readText() }
        val success = process.waitFor() == 0
        val artifact = findArtifact(workspaceRoot, target)
        return UniversalBuildResult(
            target,
            command,
            success,
            output,
            artifact,
            artifact?.parentFile?.absolutePath
        )
    }

    fun generateAutoDocumentation(
        workspaceRoot: File,
        tunnelUrl: String
    ): Result<File> = runCatching {
        val readme = File(workspaceRoot, "README.generated.md")
        val content = buildString {
            appendLine("# Generated Workspace Documentation")
            appendLine()
            appendLine("Tunnel: ${tunnelUrl.ifBlank { "not configured" }}")
        }
        readme.writeText(content)
        readme
    }

    fun createShareArtifactIntent(artifact: File): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            artifact
        )
        return Intent(Intent.ACTION_SEND).apply {
            type = "*/*"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun findArtifact(workspaceRoot: File, target: BuildTargetType): File? {
        val extensions = if (target == BuildTargetType.ANDROID_APK_DEBUG ||
            target == BuildTargetType.ANDROID_APK_RELEASE
        ) listOf("apk", "aab") else listOf("zip", "tar", "gz", "whl")

        return workspaceRoot.walkTopDown()
            .filter { it.isFile && it.extension.lowercase() in extensions }
            .sortedByDescending { it.lastModified() }
            .firstOrNull()
    }
}
