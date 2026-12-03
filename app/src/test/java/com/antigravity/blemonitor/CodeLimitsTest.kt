package com.antigravity.blemonitor

import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import java.io.File

/**
 * Mechanically enforces repository-wide size, line-width, and function-length limits
 * across all production and test Kotlin files with zero baselines.
 */
class CodeLimitsTest {
    @get:Rule
    val timeout: Timeout = Timeout.millis(1_000)

    @Test
    fun allKotlinFilesStayWithin250Lines() {
        val violations =
            allKotlinFiles().mapNotNull { file ->
                val count = file.readLines().size
                if (count > MAX_FILE_LINES) {
                    "${relPath(file)}: $count lines (max $MAX_FILE_LINES)"
                } else {
                    null
                }
            }
        assertTrue(
            "File line-limit violations:\n${violations.joinToString("\n")}",
            violations.isEmpty()
        )
    }

    @Test
    fun allKotlinLinesStayWithin100Characters() {
        val violations = mutableListOf<String>()
        for (file in allKotlinFiles()) {
            file.readLines().forEachIndexed { idx, line ->
                val skip = line.startsWith("package ") || line.startsWith("import ")
                if (!skip && line.length > MAX_LINE_CHARS) {
                    violations.add("${relPath(file)}:${idx + 1} (${line.length} chars)")
                }
            }
        }
        assertTrue("Line-width violations:\n${violations.joinToString("\n")}", violations.isEmpty())
    }

    @Test
    fun composableAndTestFunctionsStayWithinLengthBudgets() {
        val violations = mutableListOf<String>()
        for (file in allKotlinFiles()) {
            violations.addAll(checkAnnotatedFunctions(file, "@Composable", MAX_COMPOSABLE_LINES))
            violations.addAll(checkAnnotatedFunctions(file, "@Test", MAX_TEST_LINES))
        }
        assertTrue(
            "Function-length violations:\n${violations.joinToString("\n")}",
            violations.isEmpty()
        )
    }

    @Test
    fun productionCodeNeverCallsPrintOrPrintln() {
        val mainDir = File(resolveAppDir(), "src/main/java")
        val forbidden = Regex("""\bprint(ln)?\s*\(""")
        val violations = mutableListOf<String>()
        mainDir.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { file ->
            file.readLines().forEachIndexed { idx, line ->
                if (forbidden.containsMatchIn(line)) {
                    violations.add("${relPath(file)}:${idx + 1}: ${line.trim()}")
                }
            }
        }
        assertTrue("Forbidden print calls:\n${violations.joinToString("\n")}", violations.isEmpty())
    }

    private fun checkAnnotatedFunctions(
        file: File,
        annotation: String,
        limit: Int
    ): List<String> {
        val lines = file.readLines()
        val violations = mutableListOf<String>()
        var i = 0
        while (i < lines.size) {
            val matches = lines[i].trim().startsWith(annotation)
            val funIdx = if (matches) findFunctionHeader(lines, i + 1) else null
            if (funIdx == null) {
                i++
                continue
            }
            val endIdx = findBlockEnd(lines, funIdx)
            val span = endIdx - funIdx + 1
            if (span > limit) {
                violations.add("${relPath(file)}:${funIdx + 1} $annotation ($span lines > $limit)")
            }
            i = endIdx + 1
        }
        return violations
    }

    private fun findFunctionHeader(
        lines: List<String>,
        start: Int
    ): Int? {
        val limit = minOf(lines.size, start + 5)
        for (idx in start until limit) {
            val trimmed = lines[idx].trim()
            if (trimmed.startsWith("@")) continue
            return if (trimmed.contains("fun ")) idx else null
        }
        return null
    }

    private fun findBlockEnd(
        lines: List<String>,
        start: Int
    ): Int {
        var depth = 0
        var seenBrace = false
        for (idx in start until lines.size) {
            val opens = lines[idx].count { it == '{' }
            val closes = lines[idx].count { it == '}' }
            if (opens > 0) seenBrace = true
            depth += opens - closes
            if (seenBrace && depth <= 0) return idx
        }
        return start
    }

    private fun allKotlinFiles(): List<File> {
        val appDir = resolveAppDir()
        return listOf(File(appDir, "src/main/java"), File(appDir, "src/test/java"))
            .filter { it.exists() }
            .flatMap { dir ->
                dir.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
            }
    }

    private fun resolveAppDir(): File {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        return if (File(cwd, "src/main/java").exists()) cwd else File(cwd, "app")
    }

    private fun relPath(file: File): String = file.relativeTo(resolveAppDir()).path

    companion object {
        private const val MAX_FILE_LINES = 250
        private const val MAX_LINE_CHARS = 100
        private const val MAX_COMPOSABLE_LINES = 65
        private const val MAX_TEST_LINES = 30
    }
}
