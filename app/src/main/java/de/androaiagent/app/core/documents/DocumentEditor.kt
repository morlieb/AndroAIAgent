package de.androaiagent.app.core.documents

/**
 * Pure, Android-free document editing engine for co-editing Markdown documents
 * with the agent. All operations are deterministic and unit-testable; persistence
 * (NoteRepository / DocumentHistory) lives outside this object.
 */
object DocumentEditor {

    data class Stats(val chars: Int, val words: Int, val lines: Int, val paragraphs: Int, val headings: Int)

    data class Heading(val level: Int, val title: String, val lineIndex: Int)

    sealed class DiffLine {
        data class Same(val text: String) : DiffLine()
        data class Added(val text: String) : DiffLine()
        data class Removed(val text: String) : DiffLine()
    }

    /** Lines without the phantom trailing element produced by a final newline. */
    private fun splitLines(text: String): List<String> {
        if (text.isEmpty()) return emptyList()
        val lines = text.lines()
        return if (text.endsWith("\n") && lines.lastOrNull().orEmpty().isEmpty()) lines.dropLast(1) else lines
    }

    fun stats(text: String): Stats {
        val lines = splitLines(text)
        val words = text.split(Regex("\\s+")).filter { it.isNotBlank() }.size
        val paragraphs = text.split(Regex("\\n\\s*\\n")).filter { it.isNotBlank() }.size
        return Stats(
            chars = text.length,
            words = words,
            lines = lines.size,
            paragraphs = paragraphs,
            headings = lines.count { isHeading(it) }
        )
    }

    fun outline(text: String): List<Heading> =
        splitLines(text).mapIndexedNotNull { idx, line ->
            val level = headingLevel(line)
            if (level > 0) Heading(level, line.trimStart('#').trim(), idx) else null
        }

    private fun headingLevel(line: String): Int {
        var n = 0
        while (n < line.length && line[n] == '#') n++
        return if (n in 1..6 && n < line.length && line[n] == ' ') n else 0
    }

    private fun isHeading(line: String): Boolean = headingLevel(line) > 0

    fun append(text: String, addition: String): String =
        if (text.isBlank()) addition.trimEnd() + "\n"
        else text.trimEnd() + "\n\n" + addition.trimEnd() + "\n"

    /** Insert [addition] at a character [offset] (clamped to the text bounds). */
    fun insertAt(text: String, offset: Int, addition: String): String {
        if (addition.isEmpty()) return text
        val pos = offset.coerceIn(0, text.length)
        val before = text.take(pos)
        val after = text.drop(pos)
        val needsSpaceBefore = before.isNotEmpty() && !before.endsWith("\n") && !addition.startsWith("\n")
        val needsSpaceAfter = after.isNotEmpty() && !after.startsWith("\n") && !addition.endsWith("\n")
        return buildString {
            append(before)
            if (needsSpaceBefore) append("\n")
            append(addition)
            if (needsSpaceAfter) append("\n")
            append(after)
        }
    }

    /** Insert [addition] directly below the first heading whose title contains [headingQuery] (case-insensitive). */
    fun insertAfterHeading(text: String, headingQuery: String, addition: String): String? {
        val lines = splitLines(text)
        val idx = lines.indexOfFirst { isHeading(it) && it.trimStart('#').trim().contains(headingQuery, ignoreCase = true) }
        if (idx < 0) return null
        val insertAt = idx + 1
        return buildList { addAll(lines.take(insertAt)); add(""); addAll(addition.lines()); addAll(lines.drop(insertAt)) }
            .joinToString("\n") + "\n"
    }

    /** Replace the first occurrence of [oldText]; returns null when not found. */
    fun replaceFirst(text: String, oldText: String, newText: String): String? {
        val pos = text.indexOf(oldText)
        return if (pos < 0) null else text.replaceRange(pos, pos + oldText.length, newText)
    }

    /** Delete the 1-based inclusive line range [fromLine]..[toLine]; out-of-range values are clamped. */
    fun deleteLines(text: String, fromLine: Int, toLine: Int): String {
        val lines = splitLines(text).toMutableList()
        val from = (fromLine - 1).coerceIn(0, lines.size)
        val to = (toLine - 1).coerceIn(from - 1, lines.size - 1)
        if (from > to) return text
        repeat(to - from + 1) { lines.removeAt(from) }
        return lines.joinToString("\n") + if (lines.isNotEmpty()) "\n" else ""
    }

    /** Apply a Markdown formatting marker to the line at [lineIndex] (1-based). */
    fun formatLine(text: String, lineIndex: Int, style: String): String {
        val lines = splitLines(text).toMutableList()
        val idx = (lineIndex - 1).coerceIn(0, lines.size.coerceAtLeast(1) - 1)
        if (lines.isEmpty()) return text
        lines[idx] = when (style.lowercase()) {
            "h1" -> "# " + lines[idx].trimStart('#', ' ')
            "h2" -> "## " + lines[idx].trimStart('#', ' ')
            "h3" -> "### " + lines[idx].trimStart('#', ' ')
            "bold" -> "**${lines[idx]}**"
            "italic" -> "*${lines[idx]}*"
            "bullet" -> if (lines[idx].startsWith("- ")) lines[idx] else "- ${lines[idx]}"
            "quote" -> if (lines[idx].startsWith("> ")) lines[idx] else "> ${lines[idx]}"
            "code" -> "```\n${lines[idx]}\n```"
            else -> lines[idx]
        }
        return lines.joinToString("\n") + "\n"
    }

    /** Line-based LCS diff. O(n*m) — intended for agent documents (<= 60k chars). */
    fun diff(oldText: String, newText: String): List<DiffLine> {
        val a = splitLines(oldText)
        val b = splitLines(newText)
        val dp = Array(a.size + 1) { IntArray(b.size + 1) }
        for (i in a.size - 1 downTo 0) for (j in b.size - 1 downTo 0) {
            dp[i][j] = if (a[i] == b[j]) dp[i + 1][j + 1] + 1 else maxOf(dp[i + 1][j], dp[i][j + 1])
        }
        val out = mutableListOf<DiffLine>()
        var i = 0; var j = 0
        while (i < a.size && j < b.size) {
            when {
                a[i] == b[j] -> { out += DiffLine.Same(a[i]); i++; j++ }
                dp[i + 1][j] >= dp[i][j + 1] -> { out += DiffLine.Removed(a[i]); i++ }
                else -> { out += DiffLine.Added(b[j]); j++ }
            }
        }
        while (i < a.size) { out += DiffLine.Removed(a[i]); i++ }
        while (j < b.size) { out += DiffLine.Added(b[j]); j++ }
        return out
    }

    fun formatDiff(diff: List<DiffLine>): String = diff.joinToString("\n") { when (it) {
        is DiffLine.Same -> "  ${it.text}"
        is DiffLine.Added -> "+ ${it.text}"
        is DiffLine.Removed -> "- ${it.text}"
    } }

    /** Keep edits inside the document cap used by the repositories (60k chars). */
    fun clamp(text: String, maxChars: Int = 60_000): String =
        if (text.length > maxChars) text.take(maxChars) else text
}
