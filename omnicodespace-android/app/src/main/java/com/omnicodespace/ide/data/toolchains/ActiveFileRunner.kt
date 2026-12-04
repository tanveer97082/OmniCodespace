package com.omnicodespace.ide.data.toolchains

import java.io.File

/**
 * One-Click Run / Debug Active File engine.
 * Detects source language from file extension, builds the appropriate native ARM64
 * compile/run shell command, and extracts error line numbers from stderr for live
 * error-line highlighting inside CodeEditorView.
 */
object ActiveFileRunner {

    data class RunPlan(
        val language: String,
        val shellCommand: String
    )

    fun buildRunPlan(file: File): RunPlan {
        val abs = file.absolutePath
        val nameNoExt = file.nameWithoutExtension
        val parentDir = file.parentFile?.absolutePath ?: "."

        return when (file.extension.lowercase()) {
            "py" -> RunPlan("Python", "python3 \"$abs\"")
            "js", "mjs", "cjs" -> RunPlan("Node.js", "node \"$abs\"")
            "go" -> RunPlan("Go", "go run \"$abs\"")
            "rs" -> RunPlan(
                "Rust",
                "rustc \"$abs\" -o \"$parentDir/$nameNoExt\" && \"$parentDir/$nameNoExt\""
            )
            "java" -> RunPlan(
                "Java (OpenJDK 21)",
                "javac \"$abs\" && java -cp \"$parentDir\" $nameNoExt"
            )
            "c" -> RunPlan(
                "C (Clang)",
                "clang \"$abs\" -o \"$parentDir/$nameNoExt\" && \"$parentDir/$nameNoExt\""
            )
            "cpp", "cc", "cxx" -> RunPlan(
                "C++ (Clang++)",
                "clang++ -std=c++20 \"$abs\" -o \"$parentDir/$nameNoExt\" && \"$parentDir/$nameNoExt\""
            )
            "sh" -> RunPlan("Shell", "/system/bin/sh \"$abs\"")
            else -> RunPlan("Shell", "echo \"Unsupported runnable extension: .${file.extension}\"")
        }
    }

    private val errorLinePatterns = listOf(
        // Python traceback: File "app.py", line 14
        Regex("""File\s+"[^"]+",\s+line\s+(\d+)"""),
        // Clang / GCC / Go / Rust / Java / Node: path/to/file.ext:14:5: error
        Regex("""[A-Za-z0-9_.\-/]+\.(?:py|js|go|rs|java|c|cpp|kt|sh):(\d+)(?::\d+)?""")
    )

    /**
     * Parses compiler or runtime stderr lines to detect offending 1-based line numbers.
     */
    fun extractErrorLineNumber(stderrLine: String): Int? {
        for (pattern in errorLinePatterns) {
            val match = pattern.find(stderrLine)
            val line = match?.groupValues?.getOrNull(1)?.toIntOrNull()
            if (line != null && line > 0) return line
        }
        return null
    }
}
