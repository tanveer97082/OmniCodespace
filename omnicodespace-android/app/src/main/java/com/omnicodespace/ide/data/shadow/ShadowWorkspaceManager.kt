package com.omnicodespace.ide.data.shadow

import com.omnicodespace.ide.data.lsp.LspDiagnosticItem
import com.omnicodespace.ide.data.lsp.LspDiagnosticManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class ShadowFilePatch(
    val relativePath: String,
    val originalContent: String,
    val proposedContent: String,
    val unifiedDiff: String
)

data class ShadowStageReport(
    val shadowDir: File,
    val checkpointId: String,
    val patches: List<ShadowFilePatch>,
    val diagnostics: List<LspDiagnosticItem>,
    val securityWarnings: List<String>
)

/**
 * Phase 4 Isolated Shadow Workspace & Atomic Multi-File Diff Manager.
 * Stages AI-generated multi-file patches inside `.omni_shadow/stage/`, runs LSP + secret leak
 * verification before live files are touched, creates rollback checkpoints in
 * `.omni_shadow/checkpoints/<id>/`, and supports Accept File, Accept All, and Rollback Checkpoint.
 */
@Singleton
class ShadowWorkspaceManager @Inject constructor(
    private val lspDiagnosticManager: LspDiagnosticManager
) {
    private var lastCheckpointId: String? = null

    suspend fun stagePatchesInShadow(
        workspaceRoot: File,
        proposedFiles: Map<String, String>,
        originalContents: Map<String, String> = emptyMap()
    ): ShadowStageReport = withContext(Dispatchers.IO) {
        val shadowBase = File(workspaceRoot, ".omni_shadow").apply { mkdirs() }
        val stageDir = File(shadowBase, "stage").apply {
            if (exists()) deleteRecursively()
            mkdirs()
        }

        val checkpointId = "chk_${System.currentTimeMillis()}"
        val patches = mutableListOf<ShadowFilePatch>()
        val securityWarnings = mutableListOf<String>()

        proposedFiles.forEach { (rawRel, proposedContent) ->
            val rel = rawRel.replace("\\", "/").trimStart('/')
            val liveFile = resolveSafe(workspaceRoot, rel)
            val originalContent = originalContents[rel]
                ?: if (liveFile.exists() && liveFile.isFile) liveFile.readText() else ""

            val shadowFile = resolveSafe(stageDir, rel)
            shadowFile.parentFile?.mkdirs()
            shadowFile.writeText(proposedContent)

            securityWarnings.addAll(scanForExposedSecrets(rel, proposedContent))

            patches.add(
                ShadowFilePatch(
                    relativePath = rel,
                    originalContent = originalContent,
                    proposedContent = proposedContent,
                    unifiedDiff = computeUnifiedDiff(rel, originalContent, proposedContent)
                )
            )
        }

        // Run LSP / compiler checks inside the isolated .omni_shadow/stage/ tree
        val diagnostics = lspDiagnosticManager.analyzeWorkspace(stageDir)

        ShadowStageReport(
            shadowDir = stageDir,
            checkpointId = checkpointId,
            patches = patches,
            diagnostics = diagnostics,
            securityWarnings = securityWarnings
        )
    }

    suspend fun acceptFile(workspaceRoot: File, patch: ShadowFilePatch): Boolean =
        withContext(Dispatchers.IO) {
            createCheckpointBackup(workspaceRoot, listOf(patch.relativePath))
            val liveFile = resolveSafe(workspaceRoot, patch.relativePath)
            liveFile.parentFile?.mkdirs()
            liveFile.writeText(patch.proposedContent)
            true
        }

    suspend fun acceptAll(workspaceRoot: File, patches: List<ShadowFilePatch>): Int =
        withContext(Dispatchers.IO) {
            createCheckpointBackup(workspaceRoot, patches.map { it.relativePath })
            var applied = 0
            patches.forEach { patch ->
                val liveFile = resolveSafe(workspaceRoot, patch.relativePath)
                liveFile.parentFile?.mkdirs()
                liveFile.writeText(patch.proposedContent)
                applied++
            }
            applied
        }

    suspend fun rollbackLastCheckpoint(workspaceRoot: File): Int = withContext(Dispatchers.IO) {
        val chkId = lastCheckpointId ?: return@withContext 0
        val chkDir = File(workspaceRoot, ".omni_shadow/checkpoints/$chkId")
        if (!chkDir.exists()) return@withContext 0

        val createdManifest = File(chkDir, CREATED_FILES_MANIFEST)
        val createdPaths = if (createdManifest.isFile) {
            createdManifest.readLines().filter(String::isNotBlank)
        } else {
            emptyList()
        }
        var restored = 0
        val backupRoot = File(chkDir, "files").takeIf { it.isDirectory } ?: chkDir
        backupRoot.walkTopDown()
            .filter { it.isFile && it.name != CREATED_FILES_MANIFEST }
            .forEach { backup ->
                val rel = backup.canonicalPath
                    .removePrefix(backupRoot.canonicalPath)
                    .trimStart(File.separatorChar)
                    .replace(File.separatorChar, '/')
                val liveTarget = resolveSafe(workspaceRoot, rel)
                liveTarget.parentFile?.mkdirs()
                liveTarget.writeText(backup.readText())
                restored++
            }
        createdPaths.forEach { relativePath ->
            val createdFile = resolveSafe(workspaceRoot, relativePath)
            if (createdFile.isFile && createdFile.delete()) restored++
            createdFile.parentFile?.let { parent ->
                if (parent.exists() && parent.list().isNullOrEmpty()) parent.delete()
            }
        }
        restored
    }

    private fun createCheckpointBackup(workspaceRoot: File, relativePaths: List<String>) {
        val chkId = "chk_${System.currentTimeMillis()}"
        val chkDir = File(workspaceRoot, ".omni_shadow/checkpoints/$chkId").apply { mkdirs() }
        val createdPaths = mutableListOf<String>()
        relativePaths.forEach { rel ->
            val live = resolveSafe(workspaceRoot, rel)
            if (live.exists() && live.isFile) {
                val backup = resolveSafe(File(chkDir, "files"), rel)
                backup.parentFile?.mkdirs()
                backup.writeText(live.readText())
            } else {
                createdPaths += rel
            }
        }
        if (createdPaths.isNotEmpty()) {
            File(chkDir, CREATED_FILES_MANIFEST).writeText(createdPaths.joinToString("\n"))
        }
        lastCheckpointId = chkId
    }

    private fun resolveSafe(root: File, relativePath: String): File {
        val candidate = File(root, relativePath.trimStart('/'))
        val rootCanonical = root.canonicalPath
        val candCanonical = candidate.canonicalPath
        require(candCanonical == rootCanonical || candCanonical.startsWith("$rootCanonical${File.separator}")) {
            "Unsafe shadow path: $relativePath"
        }
        return candidate
    }

    private fun scanForExposedSecrets(relPath: String, content: String): List<String> {
        val warnings = mutableListOf<String>()
        SECRET_PATTERNS.forEach { (label, regex) ->
            if (regex.containsMatchIn(content)) {
                warnings.add("Potential hardcoded $label in $relPath — move to Encrypted Secrets Vault.")
            }
        }
        return warnings
    }

    private fun computeUnifiedDiff(relPath: String, before: String, after: String): String {
        val oldLines = if (before.isEmpty()) emptyList() else before.lines()
        val newLines = if (after.isEmpty()) emptyList() else after.lines()
        val sb = StringBuilder()
        sb.appendLine("--- a/$relPath")
        sb.appendLine("+++ b/$relPath")

        val maxLen = maxOf(oldLines.size, newLines.size)
        for (i in 0 until maxLen) {
            val o = oldLines.getOrNull(i)
            val n = newLines.getOrNull(i)
            when {
                o == n && o != null -> sb.appendLine("  $o")
                o != null && n == null -> sb.appendLine("- $o")
                o == null && n != null -> sb.appendLine("+ $n")
                else -> {
                    sb.appendLine("- $o")
                    sb.appendLine("+ $n")
                }
            }
        }
        return sb.toString()
    }

    companion object {
        private const val CREATED_FILES_MANIFEST = ".omni-created-files"
        private val SECRET_PATTERNS = listOf(
            "GitHub Token" to Regex("""gh[pousr]_[A-Za-z0-9_]{24,}"""),
            "OpenAI / API Secret" to Regex("""sk-[A-Za-z0-9]{24,}"""),
            "AWS Access Key" to Regex("""AKIA[0-9A-Z]{16}"""),
            "Private Key Block" to Regex("""-----BEGIN (?:RSA |EC )?PRIVATE KEY-----""")
        )
    }
}
