package de.androaiagent.app.core.agent

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter

data class SimpleTodo(
    val id: String,
    val title: String,
    val status: String,
    val priority: String,
    val dueDate: String,
    val category: String,
    val notes: String,
    val calendarEventId: String? = null
)

data class SimpleEvent(
    val id: String,
    val title: String,
    val startIso: String,
    val endIso: String,
    val location: String = "",
    val description: String = "",
    val source: String = "local"
)

data class DocDeadlineItem(
    val docId: String,
    val title: String,
    val relPath: String,
    val date: String,
    val kind: String,
    val line: String
)

data class FreeSlot(
    val startIso: String,
    val endIso: String,
    val label: String
)

data class ReconciliationReport(
    val summary: String,
    val overdue: List<SimpleTodo>,
    val unscheduled: List<Pair<SimpleTodo, FreeSlot?>>,
    val docMismatches: List<String>,
    val newDocDeadlines: List<DocDeadlineItem>,
    val calendarConflicts: List<String>,
    val matchedCount: Int
)

object Reconciler {
    private val stopwords = setOf(
        "der", "die", "das", "ein", "eine", "einen", "und", "oder", "für", "mit", "bis", "zum", "zur", "den",
        "the", "and", "for", "with", "due", "from", "into", "this", "that", "task", "todo", "notiz", "note"
    )
    private val tokenRegex = Regex("[a-zA-ZäöüÄÖÜß0-9]{3,}")
    private val isoFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")
    private val hmFmt = DateTimeFormatter.ofPattern("HH:mm")

    fun parseDateTime(raw: String): LocalDateTime? {
        val s = raw.trim().replace("Z", "").replace(' ', 'T')
        if (s.isEmpty()) return null
        return runCatching {
            when {
                s.length == 10 && s[4] == '-' -> LocalDate.parse(s).atTime(9, 0)
                s.contains('.') && s.length == 10 -> {
                    val p = s.split(".")
                    LocalDate.of(p[2].toInt(), p[1].toInt(), p[0].toInt()).atTime(9, 0)
                }
                s.length >= 16 -> LocalDateTime.parse(s.take(16))
                else -> LocalDateTime.parse(s)
            }
        }.getOrNull()
    }

    private fun keywords(text: String): Set<String> =
        tokenRegex.findAll(text.lowercase()).map { it.value }.filter { it !in stopwords }.toSet()

    fun findFreeSlots(
        day: LocalDate,
        events: List<SimpleEvent>,
        durationMin: Int = 60,
        workStartHour: Int = 9,
        workEndHour: Int = 18
    ): List<FreeSlot> {
        val windowStart = day.atTime(LocalTime.of(workStartHour.coerceIn(0, 22), 0))
        val windowEnd = day.atTime(LocalTime.of(workEndHour.coerceIn(1, 23), 59))
        val neededMin = durationMin.coerceIn(10, 480).toLong()

        val busy = events.mapNotNull { ev ->
            val s = parseDateTime(ev.startIso) ?: return@mapNotNull null
            val e = parseDateTime(ev.endIso) ?: return@mapNotNull null
            if (s.isBefore(windowEnd) && e.isAfter(windowStart)) {
                (if (s.isBefore(windowStart)) windowStart else s) to (if (e.isAfter(windowEnd)) windowEnd else e)
            } else null
        }.sortedBy { it.first }

        val slots = mutableListOf<FreeSlot>()
        var cursor = windowStart
        for ((bs, be) in busy) {
            if (!cursor.plusMinutes(neededMin).isAfter(bs)) {
                slots.add(FreeSlot(cursor.format(isoFmt), bs.format(isoFmt), "${cursor.toLocalDate()} ${cursor.format(hmFmt)}–${bs.format(hmFmt)}"))
            }
            if (be.isAfter(cursor)) cursor = be
        }
        if (!cursor.plusMinutes(neededMin).isAfter(windowEnd)) {
            slots.add(FreeSlot(cursor.format(isoFmt), windowEnd.format(isoFmt), "${cursor.toLocalDate()} ${cursor.format(hmFmt)}–${windowEnd.format(hmFmt)}"))
        }
        return slots
    }

    fun reconcile(
        openTodos: List<SimpleTodo>,
        allTodos: List<SimpleTodo>,
        events: List<SimpleEvent>,
        docDeadlines: List<DocDeadlineItem>,
        today: LocalDate = LocalDate.now(),
        daysAhead: Int = 14,
        lang: String = "de"
    ): ReconciliationReport {
        val todayIso = today.toString()
        val overdue = mutableListOf<SimpleTodo>()
        val unscheduled = mutableListOf<Pair<SimpleTodo, FreeSlot?>>()
        val docMismatches = mutableListOf<String>()
        val newDocDeadlines = mutableListOf<DocDeadlineItem>()
        var matchedCount = 0

        for (td in openTodos) {
            val tdKws = keywords("${td.title} ${td.notes} ${td.category}")
            val due = td.dueDate.trim()
            if (due.isNotEmpty() && due < todayIso) overdue.add(td)

            val evMatch = events.firstOrNull { ev ->
                td.calendarEventId == ev.id || (tdKws.isNotEmpty() && tdKws.intersect(keywords("${ev.title} ${ev.description}")).isNotEmpty())
            }
            if (evMatch != null) {
                matchedCount++
            } else if (due.isNotEmpty()) {
                val dueDay = runCatching { LocalDate.parse(due) }.getOrNull()
                val slot = dueDay?.let { findFreeSlots(it, events, 60).firstOrNull() }
                unscheduled.add(td to slot)
            }

            for (dl in docDeadlines) {
                if (dl.date.isBlank()) continue
                val dlKws = keywords("${dl.title} ${dl.line}")
                if (tdKws.isNotEmpty() && tdKws.intersect(dlKws).isNotEmpty() && due != dl.date) {
                    docMismatches.add("[${td.id}] ${td.title}: Todo=${due.ifBlank { "-" }} vs ${dl.relPath}=${dl.date}")
                }
            }
        }

        val allTodoKwSets = allTodos.map { keywords("${it.title} ${it.notes}") }
        for (dl in docDeadlines) {
            if (dl.date.isBlank()) continue
            val dlKws = keywords("${dl.title} ${dl.line}")
            if (allTodoKwSets.none { it.isNotEmpty() && dlKws.intersect(it).isNotEmpty() }) {
                newDocDeadlines.add(dl)
            }
        }

        val conflicts = mutableListOf<String>()
        for (i in events.indices) {
            val s1 = parseDateTime(events[i].startIso) ?: continue
            val e1 = parseDateTime(events[i].endIso) ?: continue
            for (j in i + 1 until events.size) {
                val s2 = parseDateTime(events[j].startIso) ?: continue
                val e2 = parseDateTime(events[j].endIso) ?: continue
                if (s1.isBefore(e2) && e1.isAfter(s2)) {
                    conflicts.add("${events[i].title} (${events[i].startIso}) ↔ ${events[j].title} (${events[j].startIso})")
                }
            }
        }

        val lines = mutableListOf<String>()
        if (lang == "de") {
            lines.add("Abgleich ($todayIso, +${daysAhead}T): ${openTodos.size} offene Todos · ${events.size} Termine · ${docDeadlines.size} Dokument-Hinweise")
            if (overdue.isNotEmpty()) {
                lines.add("⚠ Überfällig:")
                overdue.take(6).forEach { lines.add("  - [${it.id}] ${it.title} (war fällig: ${it.dueDate})") }
            }
            if (unscheduled.isNotEmpty()) {
                lines.add("📅 Todos ohne Termin-Block:")
                unscheduled.take(6).forEach { (td, sl) ->
                    val s = sl?.let { " → frei: ${it.label}" } ?: ""
                    lines.add("  - [${td.id}] ${td.title} (bis ${td.dueDate}, ${td.priority})$s")
                }
            }
            if (docMismatches.isNotEmpty()) {
                lines.add("📄 Abweichende Fristen in Dokumenten:")
                docMismatches.take(6).forEach { lines.add("  - $it") }
            }
            if (newDocDeadlines.isNotEmpty()) {
                lines.add("🆕 Neue Fristen in Dokumenten:")
                newDocDeadlines.take(6).forEach { lines.add("  - ${it.date} (${it.relPath}): ${it.line.take(90)}") }
            }
            if (conflicts.isNotEmpty()) {
                lines.add("⛔ Termin-Überschneidungen:")
                conflicts.take(5).forEach { lines.add("  - $it") }
            }
            if (matchedCount > 0) lines.add("✅ Mit Kalender verknüpft: $matchedCount")
            if (overdue.isEmpty() && unscheduled.isEmpty() && docMismatches.isEmpty() && newDocDeadlines.isEmpty() && conflicts.isEmpty()) {
                lines.add("✅ Alles konsistent – keine Konflikte.")
            }
        } else {
            lines.add("Reconciliation ($todayIso, +${daysAhead}d): ${openTodos.size} open todos · ${events.size} events · ${docDeadlines.size} doc hints")
            if (overdue.isNotEmpty()) {
                lines.add("⚠ Overdue:")
                overdue.take(6).forEach { lines.add("  - [${it.id}] ${it.title} (due: ${it.dueDate})") }
            }
            if (unscheduled.isNotEmpty()) {
                lines.add("📅 Unscheduled todos with due dates:")
                unscheduled.take(6).forEach { (td, sl) ->
                    val s = sl?.let { " → free: ${it.label}" } ?: ""
                    lines.add("  - [${td.id}] ${td.title} (due ${td.dueDate}, ${td.priority})$s")
                }
            }
            if (docMismatches.isNotEmpty()) {
                lines.add("📄 Document deadline mismatches:")
                docMismatches.take(6).forEach { lines.add("  - $it") }
            }
            if (newDocDeadlines.isNotEmpty()) {
                lines.add("🆕 New document deadlines:")
                newDocDeadlines.take(6).forEach { lines.add("  - ${it.date} (${it.relPath}): ${it.line.take(90)}") }
            }
            if (conflicts.isNotEmpty()) {
                lines.add("⛔ Calendar conflicts:")
                conflicts.take(5).forEach { lines.add("  - $it") }
            }
            if (matchedCount > 0) lines.add("✅ Paired with calendar: $matchedCount")
            if (overdue.isEmpty() && unscheduled.isEmpty() && docMismatches.isEmpty() && newDocDeadlines.isEmpty() && conflicts.isEmpty()) {
                lines.add("✅ Everything consistent – no conflicts.")
            }
        }

        return ReconciliationReport(
            summary = lines.joinToString("\n"),
            overdue = overdue,
            unscheduled = unscheduled,
            docMismatches = docMismatches,
            newDocDeadlines = newDocDeadlines,
            calendarConflicts = conflicts,
            matchedCount = matchedCount
        )
    }

    fun autoPlanDay(
        day: LocalDate,
        openTodos: List<SimpleTodo>,
        existingEvents: List<SimpleEvent>,
        lang: String = "de"
    ): List<Pair<SimpleTodo, FreeSlot>> {
        val prioOrder = mapOf("high" to 0, "medium" to 1, "low" to 2)
        val sorted = openTodos
            .filter { it.calendarEventId.isNullOrBlank() }
            .sortedWith(compareBy({ prioOrder[it.priority] ?: 1 }, { it.dueDate.ifBlank { "9999-12-31" } }))

        val virtualEvents = existingEvents.toMutableList()
        val plan = mutableListOf<Pair<SimpleTodo, FreeSlot>>()
        for (td in sorted.take(5)) {
            val free = findFreeSlots(day, virtualEvents, durationMin = 60).firstOrNull() ?: break
            val start = parseDateTime(free.startIso) ?: break
            val end = start.plusMinutes(60)
            val chosen = FreeSlot(start.format(isoFmt), end.format(isoFmt), "${start.toLocalDate()} ${start.format(hmFmt)}–${end.format(hmFmt)}")
            plan.add(td to chosen)
            virtualEvents.add(SimpleEvent("virtual-${td.id}", td.title, chosen.startIso, chosen.endIso))
        }
        return plan
    }
}
