package de.androaiagent.app.core.agent

import java.time.LocalDate

data class ExtractedDateHint(
    val date: String, // ISO YYYY-MM-DD or ""
    val line: String,
    val kind: String  // "deadline" | "date" | "task_hint"
)

object DateExtractor {
    private val isoDateRegex = Regex("\\b(20\\d{2})-(0[1-9]|1[0-2])-(0[1-9]|[12]\\d|3[01])\\b")
    private val deDateRegex = Regex("\\b(0?[1-9]|[12]\\d|3[01])\\.(0?[1-9]|1[0-2])\\.(20\\d{2})\\b")
    private val deadlineCueRegex = Regex(
        "\\b(frist|fällig|faellig|deadline|due|bis\\s+(?:zum|am)?|spätestens|termin|meeting|appointment|" +
            "rechnung|steuer|vertrag|kündigung|kuendigung|todo|aufgabe|task|action\\s+item|\\[\\s\\])\\b",
        RegexOption.IGNORE_CASE
    )

    fun extract(text: String, maxItems: Int = 25): List<ExtractedDateHint> {
        val out = mutableListOf<ExtractedDateHint>()
        val seen = mutableSetOf<Pair<String, String>>()

        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            val dates = mutableListOf<String>()

            isoDateRegex.findAll(line).forEach { m ->
                dates.add(m.value)
            }
            deDateRegex.findAll(line).forEach { m ->
                try {
                    val d = LocalDate.of(
                        m.groupValues[3].toInt(),
                        m.groupValues[2].toInt(),
                        m.groupValues[1].toInt()
                    )
                    dates.add(d.toString())
                } catch (_: Exception) {
                }
            }

            val isCue = deadlineCueRegex.containsMatchIn(line)
            if (dates.isNotEmpty()) {
                for (iso in dates) {
                    val key = iso to line.take(80)
                    if (seen.add(key)) {
                        out.add(ExtractedDateHint(iso, line.take(180), if (isCue) "deadline" else "date"))
                    }
                }
            } else if (isCue && (
                    line.startsWith("- [ ]") || line.startsWith("* [ ]") ||
                        line.startsWith("TODO:", true) || line.startsWith("TASK:", true) ||
                        line.startsWith("FRIST:", true)
                    )
            ) {
                val key = "" to line.take(80)
                if (seen.add(key)) {
                    out.add(ExtractedDateHint("", line.take(180), "task_hint"))
                }
            }
            if (out.size >= maxItems) break
        }
        return out
    }
}
