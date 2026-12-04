package com.omnicodespace.ide.data.brain

import com.omnicodespace.ide.data.local.ProjectSymbolEntity
import com.omnicodespace.ide.data.local.SymbolDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class IndexSummary(
    val filesScanned: Int,
    val symbolsIndexed: Int,
    val crossFileEdges: Int,
    val durationMs: Long
)

/**
 * Phase 4 Whole-Repository AST & Dependency Indexing Engine.
 * Scans the active workspace on Dispatchers.IO across Python, Kotlin, Java, JS/TS, C/C++, Go, and Rust,
 * extracting classes, functions, imports, exports, and cross-file symbol references into Room.
 */
@Singleton
class CodebaseIndexer @Inject constructor(
    private val symbolDao: SymbolDao
) {
    private val ignoredDirs = setOf(
        ".git", ".gradle", ".omni_shadow", "node_modules", "build", "dist", "target", "__pycache__", ".venv"
    )

    suspend fun indexWorkspace(workspaceRoot: File): IndexSummary = withContext(Dispatchers.IO) {
        val started = System.currentTimeMillis()
        if (!workspaceRoot.exists()) {
            return@withContext IndexSummary(0, 0, 0, 0L)
        }

        val rootPath = workspaceRoot.canonicalPath
        val sourceFiles = collectSourceFiles(workspaceRoot)

        // Pass 1: Extract declarations & imports per file
        val rawRecords = mutableListOf<ParsedFileSymbols>()
        val definedSymbolNames = HashSet<String>()

        for (file in sourceFiles) {
            val relPath = file.canonicalPath.removePrefix(rootPath).trimStart(File.separatorChar)
                .replace(File.separatorChar, '/')
            val lang = detectLanguage(file.name) ?: continue
            val content = runCatching { file.readText() }.getOrNull() ?: continue
            val parsed = parseFile(relPath, lang, content)
            parsed.declarations.forEach { definedSymbolNames.add(it.name) }
            rawRecords.add(parsed)
        }

        // Pass 2: Resolve cross-file symbol references & build Room entities
        val entities = mutableListOf<ProjectSymbolEntity>()
        var edgeCount = 0

        for (record in rawRecords) {
            val ownNames = record.declarations.map { it.name }.toSet()
            val referenced = record.identifiers
                .filter { it in definedSymbolNames && it !in ownNames }
                .take(40)
            edgeCount += referenced.size

            val importsCsv = record.imports.take(30).joinToString(",")
            val refsCsv = referenced.joinToString(",")

            if (record.declarations.isEmpty()) {
                entities.add(
                    ProjectSymbolEntity(
                        projectRoot = rootPath,
                        filePath = record.relPath,
                        language = record.language,
                        symbolName = File(record.relPath).name,
                        symbolKind = "module",
                        lineNumber = 1,
                        importsCsv = importsCsv,
                        referencesCsv = refsCsv
                    )
                )
            } else {
                record.declarations.forEach { decl ->
                    entities.add(
                        ProjectSymbolEntity(
                            projectRoot = rootPath,
                            filePath = record.relPath,
                            language = record.language,
                            symbolName = decl.name,
                            symbolKind = decl.kind,
                            lineNumber = decl.lineNumber,
                            importsCsv = importsCsv,
                            referencesCsv = refsCsv
                        )
                    )
                }
            }
        }

        symbolDao.replaceForProject(rootPath, entities)
        IndexSummary(
            filesScanned = sourceFiles.size,
            symbolsIndexed = entities.size,
            crossFileEdges = edgeCount,
            durationMs = System.currentTimeMillis() - started
        )
    }

    private fun collectSourceFiles(dir: File): List<File> {
        val out = mutableListOf<File>()
        fun walk(current: File) {
            val children = current.listFiles() ?: return
            for (child in children) {
                if (child.isDirectory) {
                    if (child.name !in ignoredDirs && !child.name.startsWith(".")) {
                        walk(child)
                    }
                } else if (child.length() <= 512 * 1024 && detectLanguage(child.name) != null) {
                    out.add(child)
                }
            }
        }
        walk(dir)
        return out
    }

    private fun detectLanguage(fileName: String): String? {
        val lower = fileName.lowercase()
        return when {
            lower.endsWith(".kt") || lower.endsWith(".kts") -> "kotlin"
            lower.endsWith(".java") -> "java"
            lower.endsWith(".py") -> "python"
            lower.endsWith(".ts") || lower.endsWith(".tsx") -> "typescript"
            lower.endsWith(".js") || lower.endsWith(".jsx") || lower.endsWith(".mjs") -> "javascript"
            lower.endsWith(".c") || lower.endsWith(".h") || lower.endsWith(".cpp") || lower.endsWith(".hpp") -> "cpp"
            lower.endsWith(".go") -> "go"
            lower.endsWith(".rs") -> "rust"
            lower.endsWith(".xml") -> "xml"
            else -> null
        }
    }

    private fun parseFile(relPath: String, language: String, content: String): ParsedFileSymbols {
        val decls = mutableListOf<SymbolDecl>()
        val imports = LinkedHashSet<String>()
        val identifiers = LinkedHashSet<String>()

        content.lineSequence().forEachIndexed { idx, line ->
            val lineNo = idx + 1
            val trimmed = line.trim()

            // Imports across languages
            IMPORT_REGEX.find(trimmed)?.let { m ->
                imports.add(m.groupValues[1].trim())
            }

            // Declarations across Kotlin, Java, Python, JS/TS, C/C++, Go, Rust
            when (language) {
                "kotlin", "java" -> {
                    JVM_CLASS_REGEX.find(trimmed)?.let {
                        decls.add(SymbolDecl(it.groupValues[2], it.groupValues[1], lineNo))
                    }
                    KOTLIN_FUN_REGEX.find(trimmed)?.let {
                        decls.add(SymbolDecl(it.groupValues[1], "function", lineNo))
                    }
                    if (language == "java") {
                        JAVA_METHOD_REGEX.find(trimmed)?.let {
                            decls.add(SymbolDecl(it.groupValues[1], "function", lineNo))
                        }
                    }
                }
                "python" -> {
                    PY_CLASS_REGEX.find(trimmed)?.let {
                        decls.add(SymbolDecl(it.groupValues[1], "class", lineNo))
                    }
                    PY_DEF_REGEX.find(trimmed)?.let {
                        decls.add(SymbolDecl(it.groupValues[1], "function", lineNo))
                    }
                }
                "typescript", "javascript" -> {
                    JS_EXPORT_REGEX.find(trimmed)?.let {
                        decls.add(SymbolDecl(it.groupValues[2], it.groupValues[1], lineNo))
                    }
                    JS_FN_REGEX.find(trimmed)?.let {
                        decls.add(SymbolDecl(it.groupValues[1], "function", lineNo))
                    }
                }
                "go" -> {
                    GO_FUNC_REGEX.find(trimmed)?.let {
                        decls.add(SymbolDecl(it.groupValues[1], "function", lineNo))
                    }
                    GO_TYPE_REGEX.find(trimmed)?.let {
                        decls.add(SymbolDecl(it.groupValues[1], it.groupValues[2], lineNo))
                    }
                }
                "rust" -> {
                    RUST_DECL_REGEX.find(trimmed)?.let {
                        decls.add(SymbolDecl(it.groupValues[2], it.groupValues[1], lineNo))
                    }
                }
                "cpp" -> {
                    CPP_CLASS_REGEX.find(trimmed)?.let {
                        decls.add(SymbolDecl(it.groupValues[2], it.groupValues[1], lineNo))
                    }
                    CPP_FUNC_REGEX.find(trimmed)?.let {
                        decls.add(SymbolDecl(it.groupValues[1], "function", lineNo))
                    }
                }
            }

            // Collect capitalized type/class references & call identifiers
            IDENT_REGEX.findAll(trimmed).forEach { m ->
                val tok = m.value
                if (tok.length >= 3) identifiers.add(tok)
            }
        }

        return ParsedFileSymbols(
            relPath = relPath,
            language = language,
            declarations = decls.distinctBy { "${it.kind}:${it.name}" },
            imports = imports.toList(),
            identifiers = identifiers.toList()
        )
    }

    private data class SymbolDecl(val name: String, val kind: String, val lineNumber: Int)
    private data class ParsedFileSymbols(
        val relPath: String,
        val language: String,
        val declarations: List<SymbolDecl>,
        val imports: List<String>,
        val identifiers: List<String>
    )

    companion object {
        private val IMPORT_REGEX = Regex("""^(?:import|from|#include|use)\s+["<]?([A-Za-z0-9_./:-]+)""")
        private val JVM_CLASS_REGEX = Regex("""\b(class|interface|object|enum)\s+([A-Z][A-Za-z0-9_]*)""")
        private val KOTLIN_FUN_REGEX = Regex("""\bfun\s+(?:<[^>]+>\s+)?(?:[A-Za-z0-9_.]+\.)?([a-zA-Z_][A-Za-z0-9_]*)\s*\(""")
        private val JAVA_METHOD_REGEX = Regex("""(?:public|private|protected|static)\s+[A-Za-z0-9_<>, ?\[\]]+\s+([a-z_][A-Za-z0-9_]*)\s*\(""")
        private val PY_CLASS_REGEX = Regex("""^class\s+([A-Za-z_][A-Za-z0-9_]*)""")
        private val PY_DEF_REGEX = Regex("""^(?:async\s+)?def\s+([A-Za-z_][A-Za-z0-9_]*)""")
        private val JS_EXPORT_REGEX = Regex("""^export\s+(?:default\s+)?(class|interface|type|const|function)\s+([A-Za-z_][A-Za-z0-9_]*)""")
        private val JS_FN_REGEX = Regex("""^(?:async\s+)?function\s+([A-Za-z_][A-Za-z0-9_]*)""")
        private val GO_FUNC_REGEX = Regex("""^func\s+(?:\([^)]+\)\s+)?([A-Za-z_][A-Za-z0-9_]*)""")
        private val GO_TYPE_REGEX = Regex("""^type\s+([A-Za-z_][A-Za-z0-9_]*)\s+(struct|interface)""")
        private val RUST_DECL_REGEX = Regex("""^(?:pub\s+)?(?:async\s+)?(fn|struct|enum|trait)\s+([A-Za-z_][A-Za-z0-9_]*)""")
        private val CPP_CLASS_REGEX = Regex("""\b(class|struct)\s+([A-Za-z_][A-Za-z0-9_]*)""")
        private val CPP_FUNC_REGEX = Regex("""^[A-Za-z_][A-Za-z0-9_:*&<> ]+\s+([A-Za-z_][A-Za-z0-9_]*)\s*\([^;]*\)\s*\{?""")
        private val IDENT_REGEX = Regex("""\b[A-Za-z_][A-Za-z0-9_]{2,}\b""")
    }
}
