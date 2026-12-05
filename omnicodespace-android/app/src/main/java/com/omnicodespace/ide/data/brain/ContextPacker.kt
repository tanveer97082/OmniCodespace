package com.omnicodespace.ide.data.brain

import com.omnicodespace.ide.data.local.ProjectSymbolEntity
import com.omnicodespace.ide.data.local.SymbolDao
import com.omnicodespace.ide.security.SecretRedactor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class PackedContextBundle(
    val selectedFiles: List<String>,
    val symbolGraphOverview: String,
    val promptContextText: String,
    val totalChars: Int
)

/**
 * Phase 4 Semantic + Keyword + Call-Graph Context Retriever.
 * Queries the Room Symbol & Dependency Graph to automatically gather the highest-relevance
 * files, their imports, and 1-hop cross-file call-sites for any Kaggle AI / Swarm request.
 */
@Singleton
class ContextPacker @Inject constructor(
    private val symbolDao: SymbolDao,
    private val codebaseIndexer: CodebaseIndexer
) {
    suspend fun packContextForPrompt(
        workspaceRoot: File,
        userPrompt: String,
        activeFileRelPath: String? = null,
        maxFiles: Int = 8,
        maxTotalChars: Int = 24000
    ): PackedContextBundle = withContext(Dispatchers.IO) {
        val rootPath = workspaceRoot.canonicalPath
        if (symbolDao.countForProject(rootPath) == 0) {
            codebaseIndexer.indexWorkspace(workspaceRoot)
        }

        val allSymbols = symbolDao.getAllForProject(rootPath)
            .filterNot { isSensitivePath(it.filePath) }
        val keywords = extractKeywords(userPrompt)
        val fileScores = LinkedHashMap<String, Double>()

        // Always prioritize active editor file
        if (!activeFileRelPath.isNullOrBlank() && !isSensitivePath(activeFileRelPath)) {
            fileScores[activeFileRelPath] = 100.0
        }

        // Score by direct symbol/path/import match
        val matchedSymbolNames = HashSet<String>()
        for (sym in allSymbols) {
            var score = 0.0
            val lowerPath = sym.filePath.lowercase()
            val lowerName = sym.symbolName.lowercase()
            val lowerImports = sym.importsCsv.lowercase()

            for (kw in keywords) {
                if (lowerName == kw) {
                    score += 20.0
                    matchedSymbolNames.add(sym.symbolName)
                } else if (lowerName.contains(kw)) {
                    score += 10.0
                    matchedSymbolNames.add(sym.symbolName)
                }
                if (lowerPath.contains(kw)) score += 8.0
                if (lowerImports.contains(kw)) score += 4.0
            }
            if (score > 0.0) {
                fileScores[sym.filePath] = (fileScores[sym.filePath] ?: 0.0) + score
            }
        }

        // 1-hop Dependency Graph Expansion: include call-sites referencing matched symbols
        for (sym in allSymbols) {
            if (sym.referencesCsv.isBlank()) continue
            val refs = sym.referencesCsv.split(',')
            val overlap = refs.count { it in matchedSymbolNames }
            if (overlap > 0) {
                fileScores[sym.filePath] = (fileScores[sym.filePath] ?: 0.0) + overlap * 5.0
            }
        }

        // Fallback: if prompt is generic, include top entry files
        val rankedFiles = if (fileScores.isEmpty()) {
            allSymbols.map { it.filePath }.distinct().take(maxFiles)
        } else {
            fileScores.entries
                .sortedByDescending { it.value }
                .map { it.key }
                .take(maxFiles)
        }

        val overview = buildGraphOverview(allSymbols, rankedFiles)
        val body = StringBuilder()
        body.appendLine("## REPOSITORY SYMBOL & DEPENDENCY GRAPH")
        body.appendLine(overview)
        body.appendLine()
        body.appendLine("## PACKED SOURCE FILES")

        var budgetUsed = body.length
        val includedFiles = mutableListOf<String>()

        for (relPath in rankedFiles) {
            if (isSensitivePath(relPath)) continue
            val file = File(workspaceRoot, relPath)
            if (!file.exists() || !file.isFile) continue
            if (!file.canonicalPath.startsWith("$rootPath${File.separator}")) continue
            val text = runCatching { file.readText() }.getOrNull() ?: continue
            val remaining = maxTotalChars - budgetUsed
            if (remaining < 400) break

            val safeText = SecretRedactor.redact(text)
            val snippet = if (safeText.length > remaining - 120) {
                safeText.take(remaining - 120) + "\n// ... [truncated to context budget]"
            } else {
                safeText
            }
            val block = "\n### FILE: $relPath\n```\n$snippet\n```\n"
            body.append(block)
            budgetUsed += block.length
            includedFiles.add(relPath)
        }

        PackedContextBundle(
            selectedFiles = includedFiles,
            symbolGraphOverview = SecretRedactor.redact(overview),
            promptContextText = SecretRedactor.redact(body.toString()),
            totalChars = body.length
        )
    }

    private fun buildGraphOverview(
        allSymbols: List<ProjectSymbolEntity>,
        focusFiles: List<String>
    ): String {
        val grouped = allSymbols.groupBy { it.filePath }
        return focusFiles.joinToString("\n") { path ->
            val syms = grouped[path].orEmpty()
            val declNames = syms.map { "${it.symbolKind}:${it.symbolName}" }.distinct().take(8)
            val refs = syms.firstOrNull()?.referencesCsv.orEmpty().split(',').filter { it.isNotBlank() }.take(6)
            "- $path | symbols=[${declNames.joinToString(", ")}] | refs=[${refs.joinToString(", ")}]"
        }
    }

    private fun extractKeywords(prompt: String): List<String> {
        val stopWords = setOf(
            "the", "and", "for", "with", "that", "this", "from", "into", "add", "fix",
            "make", "create", "update", "code", "file", "files", "please", "want", "need"
        )
        return Regex("[A-Za-z0-9_]+")
            .findAll(prompt.lowercase())
            .map { it.value }
            .filter { it.length >= 3 && it !in stopWords }
            .distinct()
            .toList()
    }

    private fun isSensitivePath(path: String): Boolean {
        val normalized = path.replace("\\", "/").lowercase()
        val parts = normalized.split('/')
        val fileName = parts.lastOrNull().orEmpty()
        return parts.any {
            it == ".git" || it == ".omni_shadow" || it == ".env" || it.startsWith(".env.")
        } || fileName in setOf("local.properties", "secrets.properties", "credentials.json") ||
            fileName.endsWith(".jks") || fileName.endsWith(".keystore") ||
            fileName.endsWith(".p12") || fileName.endsWith(".pem") || fileName.endsWith(".key")
    }
}
