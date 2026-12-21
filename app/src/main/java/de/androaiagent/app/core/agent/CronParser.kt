package de.androaiagent.app.core.agent

import java.time.LocalDateTime

data class CronSchedule(
    val minutes: Set<Int>,
    val hours: Set<Int>,
    val daysOfMonth: Set<Int>,
    val months: Set<Int>,
    val daysOfWeekCron: Set<Int> // 0=Sun..6=Sat
)

object CronParser {
    val ALLOWED_ACTIONS = listOf(
        "notify",
        "daily_briefing",
        "reconcile",
        "auto_plan",
        "export_ics",
        "habit_reminder",
        "prompt"
    )

    private val presets = mapOf(
        "@hourly" to "0 * * * *",
        "@daily" to "0 9 * * *",
        "@morning" to "0 8 * * *",
        "@evening" to "0 20 * * *",
        "@weekly" to "0 9 * * 1"
    )

    fun parse(schedule: String): CronSchedule {
        val normalized = presets[schedule.trim().lowercase()] ?: schedule.trim()
        val parts = normalized.split(Regex("\\s+")).filter { it.isNotEmpty() }
        require(parts.size == 5) { "Expected 5 cron fields (min hour dom month dow) or preset, got '$schedule'" }
        return CronSchedule(
            minutes = parseField(parts[0], 0, 59),
            hours = parseField(parts[1], 0, 23),
            daysOfMonth = parseField(parts[2], 1, 31),
            months = parseField(parts[3], 1, 12),
            daysOfWeekCron = parseField(parts[4], 0, 6)
        )
    }

    private fun parseField(expr: String, minVal: Int, maxVal: Int): Set<Int> {
        val e = expr.trim()
        if (e == "*") return (minVal..maxVal).toSet()
        val out = linkedSetOf<Int>()
        for (rawPart in e.split(",")) {
            var part = rawPart.trim()
            if (part.isEmpty()) continue
            var step = 1
            if ("/" in part) {
                val (base, stepStr) = part.split("/", limit = 2)
                part = base
                step = stepStr.toInt().coerceAtLeast(1)
            }
            val (lo, hi) = when {
                part == "*" -> minVal to maxVal
                "-" in part -> {
                    val (a, b) = part.split("-", limit = 2)
                    a.toInt() to b.toInt()
                }
                else -> {
                    var v = part.toInt()
                    if (maxVal == 6 && v == 7) v = 0
                    v to v
                }
            }
            require(lo in minVal..maxVal && hi in minVal..maxVal && lo <= hi) {
                "Cron value out of range [$minVal..$maxVal]: $rawPart"
            }
            var cur = lo
            while (cur <= hi) {
                out.add(cur)
                cur += step
            }
        }
        require(out.isNotEmpty()) { "Empty cron field '$expr'" }
        return out
    }

    fun nextRun(schedule: String, after: LocalDateTime = LocalDateTime.now()): LocalDateTime {
        val parsed = parse(schedule)
        // java.time DayOfWeek.value: 1=Mon..7=Sun -> cron 0=Sun..6=Sat
        var cur = after.withSecond(0).withNano(0).plusMinutes(1)
        val limit = cur.plusYears(2)
        while (!cur.isAfter(limit)) {
            if (cur.monthValue !in parsed.months) {
                cur = cur.plusMonths(1).withDayOfMonth(1).withHour(0).withMinute(0)
                continue
            }
            val cronDow = if (cur.dayOfWeek.value == 7) 0 else cur.dayOfWeek.value
            if (cur.dayOfMonth !in parsed.daysOfMonth || cronDow !in parsed.daysOfWeekCron) {
                cur = cur.plusDays(1).withHour(0).withMinute(0)
                continue
            }
            if (cur.hour !in parsed.hours) {
                cur = cur.plusHours(1).withMinute(0)
                continue
            }
            if (cur.minute !in parsed.minutes) {
                cur = cur.plusMinutes(1)
                continue
            }
            return cur
        }
        throw IllegalArgumentException("No future run found for '$schedule'")
    }
}
