package de.androaiagent.app.data

import android.content.ContentValues
import de.androaiagent.app.core.agent.AgentPersistenceHooks
import de.androaiagent.app.core.agent.CronParser
import de.androaiagent.app.core.agent.DateExtractor
import de.androaiagent.app.core.agent.DocDeadlineItem
import de.androaiagent.app.core.agent.Reconciler
import de.androaiagent.app.core.agent.SavedTaskState
import de.androaiagent.app.core.agent.SimpleEvent
import de.androaiagent.app.core.agent.SimpleTodo
import de.androaiagent.app.core.agent.ToolResult
import de.androaiagent.app.core.i18n.I18n
import de.androaiagent.app.core.security.AuditHashChain
import de.androaiagent.app.core.security.FileSandbox
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

data class TimerItem(
    val id: String,
    val label: String,
    val durationSeconds: Int,
    val createdAtMs: Long,
    val expiresAtMs: Long,
    val status: String,
    val firedAtMs: Long?
)

data class NoteItem(
    val id: String,
    val slug: String,
    val title: String,
    val tags: String,
    val filePath: String,
    val content: String,
    val updatedAtMs: Long
)

data class TodoItem(
    val id: String,
    val title: String,
    val status: String,
    val priority: String,
    val dueDate: String,
    val category: String,
    val sourceDoc: String,
    val notes: String,
    val calendarEventId: String?,
    val updatedAtMs: Long
) {
    fun toSimple() = SimpleTodo(id, title, status, priority, dueDate, category, notes, calendarEventId)
}

data class CalendarEventItem(
    val id: String,
    val uid: String,
    val title: String,
    val startIso: String,
    val endIso: String,
    val location: String,
    val description: String,
    val source: String
) {
    fun toSimple() = SimpleEvent(id, title, startIso, endIso, location, description, source)
}

data class CronJobItem(
    val id: String,
    val name: String,
    val schedule: String,
    val actionType: String,
    val payload: String,
    val lang: String,
    val enabled: Boolean,
    val nextRunMs: Long,
    val lastRunMs: Long?,
    val lastStatus: String
)

data class DocumentItem(
    val id: String,
    val relPath: String,
    val filePath: String,
    val title: String,
    val ext: String,
    val content: String,
    val extractedDatesJson: String,
    val ingestedAtMs: Long
)

data class HabitItem(
    val id: String,
    val name: String,
    val frequency: String,
    val targetCount: Int,
    val streak: Int,
    val lastDoneDate: String
)

data class MemoryItem(
    val key: String,
    val value: String,
    val tags: String,
    val updatedAtMs: Long
)

data class ChatSessionItem(
    val id: String,
    val title: String,
    val pinned: Boolean,
    val modelHint: String,
    val preview: String,
    val messageCount: Int,
    val createdAtMs: Long,
    val updatedAtMs: Long
)

data class ChatMessageItem(
    val id: String,
    val role: String,
    val text: String,
    val trace: List<String>,
    val createdAtMs: Long,
    val sessionId: String = "default",
    val imagePath: String = ""
)

class AuditRepository(private val dbHelper: AgentDatabase) {
    private val lock = Any()

    private fun lastHash(): String {
        dbHelper.readableDatabase.rawQuery("SELECT entry_hash FROM audit_log ORDER BY seq DESC LIMIT 1", null).use { c ->
            return if (c.moveToFirst()) c.getString(0) else AuditHashChain.GENESIS_HASH
        }
    }

    fun log(
        sessionId: String,
        userPrompt: String,
        model: String,
        toolName: String,
        argsJson: String,
        policyDecision: String,
        approved: Boolean,
        resultSummary: String,
        undoId: String?
    ) = synchronized(lock) {
        val ts = System.currentTimeMillis()
        val prev = lastHash()
        val payload = AuditHashChain.canonicalPayload(
            ts, sessionId, userPrompt, model, toolName, argsJson, policyDecision, approved, resultSummary, undoId.orEmpty()
        )
        val hash = AuditHashChain.computeEntryHash(prev, payload)
        val cv = ContentValues().apply {
            put("timestamp_ms", ts)
            put("session_id", sessionId)
            put("user_prompt", userPrompt.take(500))
            put("model", model)
            put("tool_name", toolName)
            put("args_json", argsJson.take(1000))
            put("policy_decision", policyDecision)
            put("approved", if (approved) 1 else 0)
            put("result_summary", resultSummary.take(500))
            put("undo_id", undoId.orEmpty())
            put("prev_hash", prev)
            put("entry_hash", hash)
        }
        dbHelper.writableDatabase.insert("audit_log", null, cv)
    }

    fun recent(limit: Int = 30): List<AuditHashChain.AuditEntry> {
        val out = mutableListOf<AuditHashChain.AuditEntry>()
        dbHelper.readableDatabase.rawQuery("SELECT * FROM audit_log ORDER BY seq DESC LIMIT ?", arrayOf(limit.toString())).use { c ->
            while (c.moveToNext()) {
                out.add(readRow(c))
            }
        }
        return out
    }

    fun verifyChain(): Pair<Boolean, Int> {
        val allAsc = mutableListOf<AuditHashChain.AuditEntry>()
        dbHelper.readableDatabase.rawQuery("SELECT * FROM audit_log ORDER BY seq ASC", null).use { c ->
            while (c.moveToNext()) allAsc.add(readRow(c))
        }
        return AuditHashChain.verifyChain(allAsc)
    }

    private fun readRow(c: android.database.Cursor) = AuditHashChain.AuditEntry(
        seq = c.getLong(c.getColumnIndexOrThrow("seq")),
        timestampMs = c.getLong(c.getColumnIndexOrThrow("timestamp_ms")),
        sessionId = c.getString(c.getColumnIndexOrThrow("session_id")),
        userPrompt = c.getString(c.getColumnIndexOrThrow("user_prompt")),
        model = c.getString(c.getColumnIndexOrThrow("model")),
        toolName = c.getString(c.getColumnIndexOrThrow("tool_name")),
        argsJson = c.getString(c.getColumnIndexOrThrow("args_json")),
        policyDecision = c.getString(c.getColumnIndexOrThrow("policy_decision")),
        approved = c.getInt(c.getColumnIndexOrThrow("approved")) == 1,
        resultSummary = c.getString(c.getColumnIndexOrThrow("result_summary")),
        undoId = c.getString(c.getColumnIndexOrThrow("undo_id")),
        prevHash = c.getString(c.getColumnIndexOrThrow("prev_hash")),
        entryHash = c.getString(c.getColumnIndexOrThrow("entry_hash"))
    )
}

class UndoRepository(private val dbHelper: AgentDatabase) {
    fun record(actionType: String, descDe: String, descEn: String, payload: JSONObject): String {
        val id = UUID.randomUUID().toString().take(10)
        val cv = ContentValues().apply {
            put("id", id)
            put("created_at_ms", System.currentTimeMillis())
            put("action_type", actionType)
            put("desc_de", descDe)
            put("desc_en", descEn)
            put("payload_json", payload.toString())
            put("undone", 0)
        }
        dbHelper.writableDatabase.insert("undo_stack", null, cv)
        return id
    }

    fun canUndo(): Boolean {
        dbHelper.readableDatabase.rawQuery("SELECT id FROM undo_stack WHERE undone = 0 ORDER BY created_at_ms DESC LIMIT 1", null).use { c ->
            return c.moveToFirst()
        }
    }

    fun undoLast(container: AgentRepositories, lang: String): Pair<Boolean, String> {
        var id = ""
        var type = ""
        var desc = ""
        var payloadStr = "{}"
        dbHelper.readableDatabase.rawQuery("SELECT * FROM undo_stack WHERE undone = 0 ORDER BY created_at_ms DESC LIMIT 1", null).use { c ->
            if (!c.moveToFirst()) return false to I18n.t(lang, "undo_empty")
            id = c.getString(c.getColumnIndexOrThrow("id"))
            type = c.getString(c.getColumnIndexOrThrow("action_type"))
            desc = if (lang == "de") c.getString(c.getColumnIndexOrThrow("desc_de")) else c.getString(c.getColumnIndexOrThrow("desc_en"))
            payloadStr = c.getString(c.getColumnIndexOrThrow("payload_json"))
        }
        val p = JSONObject(payloadStr)
        when (type) {
            "timer_set" -> container.timers.hardDelete(p.getString("timer_id"))
            "timer_cancel" -> container.timers.restoreCancelled(p.getString("timer_id"))
            "note_create" -> container.notes.deleteById(p.getString("note_id"))
            "note_append" -> container.notes.restoreSnapshot(p)
            "todo_add" -> container.todos.hardDelete(p.getString("todo_id"))
            "todo_update" -> container.todos.restoreSnapshot(p)
            "event_create" -> container.calendar.hardDelete(p.getString("event_id"))
            "event_delete" -> container.calendar.restoreSnapshot(p)
            "cron_create" -> container.cron.hardDelete(p.getString("job_id"))
            "cron_delete" -> container.cron.restoreSnapshot(p)
            "habit_add" -> container.habits.hardDelete(p.getString("habit_id"))
            "memory_set" -> {
                val prev = p.optString("prev_value", "")
                if (prev.isEmpty()) container.memory.delete(p.getString("key"))
                else container.memory.setRaw(p.getString("key"), prev, p.optString("prev_tags", ""))
            }
            else -> return false to "Unsupported undo: $type"
        }
        val cv = ContentValues().apply { put("undone", 1) }
        dbHelper.writableDatabase.update("undo_stack", cv, "id = ?", arrayOf(id))
        return true to I18n.t(lang, "undo_ok", "desc" to desc)
    }
}

class TimerRepository(private val dbHelper: AgentDatabase, private val undo: UndoRepository) {
    fun create(durationSeconds: Int, label: String, lang: String): Pair<TimerItem, String> {
        val dur = durationSeconds.coerceIn(1, 86400)
        val lbl = label.trim().ifEmpty { "Timer" }
        val now = System.currentTimeMillis()
        val exp = now + dur * 1000L
        val id = UUID.randomUUID().toString().take(8)
        val cv = ContentValues().apply {
            put("id", id)
            put("label", lbl)
            put("duration_seconds", dur)
            put("created_at_ms", now)
            put("expires_at_ms", exp)
            put("status", "active")
            putNull("fired_at_ms")
        }
        dbHelper.writableDatabase.insert("timers", null, cv)
        val undoId = undo.record("timer_set", "Timer '$lbl' gelöscht", "Deleted timer '$lbl'", JSONObject().put("timer_id", id))
        return TimerItem(id, lbl, dur, now, exp, "active", null) to undoId
    }

    fun list(status: String = "active"): List<TimerItem> {
        val out = mutableListOf<TimerItem>()
        val query = if (status == "all") "SELECT * FROM timers ORDER BY expires_at_ms ASC"
        else "SELECT * FROM timers WHERE status = ? ORDER BY expires_at_ms ASC"
        val args = if (status == "all") null else arrayOf(status)
        dbHelper.readableDatabase.rawQuery(query, args).use { c ->
            while (c.moveToNext()) out.add(read(c))
        }
        return out
    }

    fun getById(id: String): TimerItem? {
        dbHelper.readableDatabase.rawQuery("SELECT * FROM timers WHERE id = ?", arrayOf(id)).use { c ->
            return if (c.moveToFirst()) read(c) else null
        }
    }

    fun resolveActive(ref: String): TimerItem? {
        val active = list("active")
        if (active.isEmpty()) return null
        val r = ref.trim().lowercase()
        if (r in setOf("latest", "last", "letzter", "letzten", "aktuell")) return active.last()
        active.firstOrNull { it.id.lowercase().startsWith(r) }?.let { return it }
        return active.firstOrNull { it.label.lowercase().contains(r) }
    }

    fun cancel(ref: String, lang: String): Triple<Boolean, TimerItem?, String> {
        val t = resolveActive(ref) ?: return Triple(false, null, I18n.t(lang, "timer_not_found", "ref" to ref))
        val cv = ContentValues().apply { put("status", "cancelled") }
        dbHelper.writableDatabase.update("timers", cv, "id = ?", arrayOf(t.id))
        undo.record("timer_cancel", "Timer '${t.label}' wiederhergestellt", "Restored timer '${t.label}'", JSONObject().put("timer_id", t.id))
        return Triple(true, t.copy(status = "cancelled"), I18n.t(lang, "timer_cancelled_ok", "label" to t.label, "id" to t.id))
    }

    fun markFired(id: String): TimerItem? {
        val t = getById(id) ?: return null
        if (t.status != "active") return null
        val now = System.currentTimeMillis()
        val cv = ContentValues().apply {
            put("status", "fired")
            put("fired_at_ms", now)
        }
        dbHelper.writableDatabase.update("timers", cv, "id = ?", arrayOf(id))
        return t.copy(status = "fired", firedAtMs = now)
    }

    fun checkExpiredNow(): List<TimerItem> {
        val now = System.currentTimeMillis()
        val due = list("active").filter { it.expiresAtMs <= now }
        return due.mapNotNull { markFired(it.id) }
    }

    fun hardDelete(id: String) {
        dbHelper.writableDatabase.delete("timers", "id = ?", arrayOf(id))
    }

    fun restoreCancelled(id: String) {
        val t = getById(id) ?: return
        if (t.expiresAtMs > System.currentTimeMillis()) {
            val cv = ContentValues().apply { put("status", "active") }
            dbHelper.writableDatabase.update("timers", cv, "id = ?", arrayOf(id))
        }
    }

    private fun read(c: android.database.Cursor) = TimerItem(
        id = c.getString(c.getColumnIndexOrThrow("id")),
        label = c.getString(c.getColumnIndexOrThrow("label")),
        durationSeconds = c.getInt(c.getColumnIndexOrThrow("duration_seconds")),
        createdAtMs = c.getLong(c.getColumnIndexOrThrow("created_at_ms")),
        expiresAtMs = c.getLong(c.getColumnIndexOrThrow("expires_at_ms")),
        status = c.getString(c.getColumnIndexOrThrow("status")),
        firedAtMs = if (c.isNull(c.getColumnIndexOrThrow("fired_at_ms"))) null else c.getLong(c.getColumnIndexOrThrow("fired_at_ms"))
    )
}

class NoteRepository(
    private val dbHelper: AgentDatabase,
    private val undo: UndoRepository,
    private val workspaceRoot: File
) {
    private val notesDir = File(workspaceRoot, "notes").apply { mkdirs() }

    private fun syncFts(id: String, title: String, tags: String, content: String) {
        if (dbHelper.ftsTableType == "none") return
        runCatching {
            dbHelper.writableDatabase.delete("notes_fts", "id = ?", arrayOf(id))
            val cv = ContentValues().apply {
                put("id", id)
                put("title", title)
                put("tags", tags)
                put("content", content)
            }
            dbHelper.writableDatabase.insert("notes_fts", null, cv)
        }
    }

    fun create(title: String, content: String, tags: String = ""): Pair<NoteItem, String> {
        val baseSlug = FileSandbox.sanitizeSlug(title)
        var slug = baseSlug
        var idx = 1
        var safeFile: File
        while (true) {
            val cand = FileSandbox.resolveSafe(workspaceRoot, "notes/$slug.md")
            if (!cand.exists()) {
                safeFile = cand
                break
            }
            idx++
            slug = "$baseSlug-$idx"
        }
        val now = System.currentTimeMillis()
        val id = UUID.randomUUID().toString().take(8)
        val ts = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
        val md = "---\ntitle: \"${title.replace("\"", "'")}\"\ncreated: $ts\ntags: [$tags]\n---\n\n# $title\n\n${content.trimEnd()}\n"
        safeFile.parentFile?.mkdirs()
        safeFile.writeText(md, Charsets.UTF_8)

        val cv = ContentValues().apply {
            put("id", id)
            put("slug", slug)
            put("title", title.trim())
            put("tags", tags.trim())
            put("file_path", safeFile.canonicalPath)
            put("content", content.trimEnd())
            put("created_at_ms", now)
            put("updated_at_ms", now)
        }
        dbHelper.writableDatabase.insert("notes", null, cv)
        syncFts(id, title.trim(), tags.trim(), content.trimEnd())
        val undoId = undo.record("note_create", "Notiz '$title' entfernt", "Removed note '$title'", JSONObject().put("note_id", id))
        return NoteItem(id, slug, title.trim(), tags.trim(), safeFile.canonicalPath, content.trimEnd(), now) to undoId
    }

    fun updateContent(ref: String, newContent: String, lang: String): Triple<Boolean, NoteItem?, String> {
        val existing = resolve(ref) ?: return Triple(false, null, I18n.t(lang, "note_not_found", "ref" to ref))
        val safeFile = FileSandbox.resolveSafe(workspaceRoot, existing.filePath)
        val prevFile = if (safeFile.exists()) safeFile.readText(Charsets.UTF_8) else existing.content
        val trimmed = newContent.trimEnd()
        safeFile.writeText(trimmed + "\n", Charsets.UTF_8)
        val now = System.currentTimeMillis()
        val cv = ContentValues().apply {
            put("content", trimmed)
            put("updated_at_ms", now)
        }
        dbHelper.writableDatabase.update("notes", cv, "id = ?", arrayOf(existing.id))
        syncFts(existing.id, existing.title, existing.tags, trimmed)
        val snap = JSONObject()
            .put("note_id", existing.id)
            .put("file_path", safeFile.canonicalPath)
            .put("prev_file", prevFile)
            .put("prev_content", existing.content)
            .put("prev_updated_ms", existing.updatedAtMs)
        undo.record("note_append", "Änderung an '${existing.title}' zurückgesetzt", "Reverted edit on '${existing.title}'", snap)
        return Triple(true, existing.copy(content = trimmed, updatedAtMs = now), I18n.t(lang, "note_appended_ok", "title" to existing.title))
    }

    fun resolve(ref: String): NoteItem? {
        val r = ref.trim().lowercase()
        if (r.isEmpty()) return null
        dbHelper.readableDatabase.rawQuery(
            "SELECT * FROM notes WHERE lower(id)=? OR lower(slug)=? OR lower(title)=? LIMIT 1",
            arrayOf(r, r, r)
        ).use { c -> if (c.moveToFirst()) return read(c) }
        dbHelper.readableDatabase.rawQuery(
            "SELECT * FROM notes WHERE lower(title) LIKE ? OR lower(slug) LIKE ? ORDER BY updated_at_ms DESC LIMIT 1",
            arrayOf("%$r%", "%$r%")
        ).use { c -> if (c.moveToFirst()) return read(c) }
        return null
    }

    fun append(ref: String, extra: String, lang: String): Triple<Boolean, NoteItem?, String> {
        val existing = resolve(ref) ?: return Triple(false, null, I18n.t(lang, "note_not_found", "ref" to ref))
        val safeFile = FileSandbox.resolveSafe(workspaceRoot, existing.filePath)
        val prevFile = if (safeFile.exists()) safeFile.readText(Charsets.UTF_8) else existing.content
        val newContent = existing.content.trimEnd() + "\n" + extra.trimEnd()
        val newFile = prevFile.trimEnd() + "\n" + extra.trimEnd() + "\n"
        val now = System.currentTimeMillis()
        safeFile.writeText(newFile, Charsets.UTF_8)
        val cv = ContentValues().apply {
            put("content", newContent)
            put("updated_at_ms", now)
        }
        dbHelper.writableDatabase.update("notes", cv, "id = ?", arrayOf(existing.id))
        syncFts(existing.id, existing.title, existing.tags, newContent)
        val snap = JSONObject()
            .put("note_id", existing.id)
            .put("file_path", safeFile.canonicalPath)
            .put("prev_file", prevFile)
            .put("prev_content", existing.content)
            .put("prev_updated_ms", existing.updatedAtMs)
        undo.record("note_append", "Änderung an '${existing.title}' zurückgesetzt", "Reverted append on '${existing.title}'", snap)
        return Triple(true, existing.copy(content = newContent, updatedAtMs = now), I18n.t(lang, "note_appended_ok", "title" to existing.title))
    }

    fun list(limit: Int = 25): List<NoteItem> {
        val out = mutableListOf<NoteItem>()
        dbHelper.readableDatabase.rawQuery("SELECT * FROM notes ORDER BY updated_at_ms DESC LIMIT ?", arrayOf(limit.toString())).use { c ->
            while (c.moveToNext()) out.add(read(c))
        }
        return out
    }

    fun search(query: String, limit: Int = 8): List<NoteItem> {
        val q = query.trim()
        if (q.isEmpty()) return list(limit)
        if (dbHelper.ftsTableType != "none") {
            val tokens = Regex("[a-zA-Z0-9äöüÄÖÜß]+").findAll(q).map { "\"${it.value}\"*" }.take(6).toList()
            if (tokens.isNotEmpty()) {
                val out = mutableListOf<NoteItem>()
                runCatching {
                    dbHelper.readableDatabase.rawQuery(
                        "SELECT n.* FROM notes_fts JOIN notes n ON n.id = notes_fts.id WHERE notes_fts MATCH ? LIMIT ?",
                        arrayOf(tokens.joinToString(" OR "), limit.toString())
                    ).use { c -> while (c.moveToNext()) out.add(read(c)) }
                }
                if (out.isNotEmpty()) return out
            }
        }
        val like = "%$q%"
        val out = mutableListOf<NoteItem>()
        dbHelper.readableDatabase.rawQuery(
            "SELECT * FROM notes WHERE title LIKE ? OR content LIKE ? OR tags LIKE ? ORDER BY updated_at_ms DESC LIMIT ?",
            arrayOf(like, like, like, limit.toString())
        ).use { c -> while (c.moveToNext()) out.add(read(c)) }
        return out
    }

    fun deleteById(id: String) {
        dbHelper.readableDatabase.rawQuery("SELECT file_path FROM notes WHERE id = ?", arrayOf(id)).use { c ->
            if (c.moveToFirst()) {
                runCatching { FileSandbox.resolveSafe(workspaceRoot, c.getString(0)).delete() }
            }
        }
        if (dbHelper.ftsTableType != "none") runCatching { dbHelper.writableDatabase.delete("notes_fts", "id = ?", arrayOf(id)) }
        dbHelper.writableDatabase.delete("notes", "id = ?", arrayOf(id))
    }

    fun restoreSnapshot(snap: JSONObject) {
        val id = snap.getString("note_id")
        val path = snap.getString("file_path")
        val prevFile = snap.getString("prev_file")
        val prevContent = snap.getString("prev_content")
        val prevUpdated = snap.getLong("prev_updated_ms")
        runCatching { FileSandbox.resolveSafe(workspaceRoot, path).writeText(prevFile, Charsets.UTF_8) }
        val cv = ContentValues().apply {
            put("content", prevContent)
            put("updated_at_ms", prevUpdated)
        }
        dbHelper.writableDatabase.update("notes", cv, "id = ?", arrayOf(id))
        dbHelper.readableDatabase.rawQuery("SELECT title, tags FROM notes WHERE id = ?", arrayOf(id)).use { c ->
            if (c.moveToFirst()) syncFts(id, c.getString(0), c.getString(1), prevContent)
        }
    }

    private fun read(c: android.database.Cursor) = NoteItem(
        id = c.getString(c.getColumnIndexOrThrow("id")),
        slug = c.getString(c.getColumnIndexOrThrow("slug")),
        title = c.getString(c.getColumnIndexOrThrow("title")),
        tags = c.getString(c.getColumnIndexOrThrow("tags")),
        filePath = c.getString(c.getColumnIndexOrThrow("file_path")),
        content = c.getString(c.getColumnIndexOrThrow("content")),
        updatedAtMs = c.getLong(c.getColumnIndexOrThrow("updated_at_ms"))
    )
}

class TodoRepository(
    private val dbHelper: AgentDatabase,
    private val undo: UndoRepository,
    private val workspaceRoot: File
) {
    private fun syncTodoMd() {
        val safe = FileSandbox.resolveSafe(workspaceRoot, "TODO.md")
        val rows = list("all")
        val sb = StringBuilder("# TODO\n\n")
        for (r in rows) {
            val box = if (r.status == "done") "x" else " "
            val meta = buildList {
                add("p:${r.priority}")
                if (r.dueDate.isNotBlank()) add("due:${r.dueDate}")
                if (r.category.isNotBlank()) add("#${r.category}")
            }.joinToString(", ")
            sb.append("- [$box] ${r.title} ($meta) <!-- id:${r.id} -->\n")
        }
        runCatching { safe.writeText(sb.toString(), Charsets.UTF_8) }
    }

    fun add(title: String, dueDate: String = "", priority: String = "medium", category: String = "", sourceDoc: String = "", notes: String = ""): Pair<TodoItem, String> {
        val prio = if (priority in setOf("low", "medium", "high")) priority else "medium"
        val id = UUID.randomUUID().toString().take(8)
        val now = System.currentTimeMillis()
        val cv = ContentValues().apply {
            put("id", id)
            put("title", title.trim())
            put("status", "open")
            put("priority", prio)
            put("due_date", dueDate.trim())
            put("category", category.trim())
            put("source_doc", sourceDoc.trim())
            put("notes", notes.trim())
            putNull("calendar_event_id")
            put("created_at_ms", now)
            put("updated_at_ms", now)
        }
        dbHelper.writableDatabase.insert("todos", null, cv)
        syncTodoMd()
        val undoId = undo.record("todo_add", "Todo '${title.trim()}' entfernt", "Removed todo '${title.trim()}'", JSONObject().put("todo_id", id))
        return TodoItem(id, title.trim(), "open", prio, dueDate.trim(), category.trim(), sourceDoc.trim(), notes.trim(), null, now) to undoId
    }

    fun list(status: String = "open"): List<TodoItem> {
        val out = mutableListOf<TodoItem>()
        val sql = if (status == "all") {
            "SELECT * FROM todos ORDER BY CASE status WHEN 'open' THEN 0 ELSE 1 END, CASE priority WHEN 'high' THEN 0 WHEN 'medium' THEN 1 ELSE 2 END, due_date ASC"
        } else {
            "SELECT * FROM todos WHERE status = ? ORDER BY CASE priority WHEN 'high' THEN 0 WHEN 'medium' THEN 1 ELSE 2 END, due_date ASC"
        }
        val args = if (status == "all") null else arrayOf(status)
        dbHelper.readableDatabase.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) out.add(read(c))
        }
        return out
    }

    fun resolve(ref: String): TodoItem? {
        val r = ref.trim().lowercase()
        if (r.isEmpty()) return null
        dbHelper.readableDatabase.rawQuery("SELECT * FROM todos WHERE lower(id)=? OR lower(title)=? LIMIT 1", arrayOf(r, r)).use { c ->
            if (c.moveToFirst()) return read(c)
        }
        dbHelper.readableDatabase.rawQuery("SELECT * FROM todos WHERE lower(title) LIKE ? ORDER BY updated_at_ms DESC LIMIT 1", arrayOf("%$r%")).use { c ->
            if (c.moveToFirst()) return read(c)
        }
        return null
    }

    fun update(ref: String, status: String? = null, dueDate: String? = null, priority: String? = null, calendarEventId: String? = null, lang: String = "de"): Triple<Boolean, TodoItem?, String> {
        val td = resolve(ref) ?: return Triple(false, null, I18n.t(lang, "todo_not_found", "ref" to ref))
        val snap = JSONObject()
            .put("id", td.id).put("title", td.title).put("status", td.status)
            .put("priority", td.priority).put("due_date", td.dueDate).put("category", td.category)
            .put("source_doc", td.sourceDoc).put("notes", td.notes).put("calendar_event_id", td.calendarEventId ?: JSONObject.NULL)
        val nStatus = if (status in setOf("open", "done")) status!! else td.status
        val nDue = dueDate?.trim() ?: td.dueDate
        val nPrio = if (priority in setOf("low", "medium", "high")) priority!! else td.priority
        val nEvId = calendarEventId ?: td.calendarEventId
        val now = System.currentTimeMillis()
        val cv = ContentValues().apply {
            put("status", nStatus)
            put("due_date", nDue)
            put("priority", nPrio)
            if (nEvId != null) put("calendar_event_id", nEvId)
            put("updated_at_ms", now)
        }
        dbHelper.writableDatabase.update("todos", cv, "id = ?", arrayOf(td.id))
        syncTodoMd()
        undo.record("todo_update", "Änderung an '${td.title}' zurückgesetzt", "Reverted '${td.title}'", snap)
        val updated = td.copy(status = nStatus, dueDate = nDue, priority = nPrio, calendarEventId = nEvId, updatedAtMs = now)
        val msg = if (status == "done") I18n.t(lang, "todo_completed_ok", "title" to updated.title)
        else I18n.t(lang, "todo_updated_ok", "title" to updated.title, "status" to nStatus, "due" to nDue.ifBlank { "-" })
        return Triple(true, updated, msg)
    }

    fun hardDelete(id: String) {
        dbHelper.writableDatabase.delete("todos", "id = ?", arrayOf(id))
        syncTodoMd()
    }

    fun restoreSnapshot(snap: JSONObject) {
        val cv = ContentValues().apply {
            put("id", snap.getString("id"))
            put("title", snap.getString("title"))
            put("status", snap.getString("status"))
            put("priority", snap.getString("priority"))
            put("due_date", snap.getString("due_date"))
            put("category", snap.getString("category"))
            put("source_doc", snap.getString("source_doc"))
            put("notes", snap.getString("notes"))
            val ev = snap.optString("calendar_event_id", "")
            if (ev.isNotEmpty() && ev != "null") put("calendar_event_id", ev) else putNull("calendar_event_id")
            put("created_at_ms", System.currentTimeMillis())
            put("updated_at_ms", System.currentTimeMillis())
        }
        dbHelper.writableDatabase.insertWithOnConflict("todos", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
        syncTodoMd()
    }

    private fun read(c: android.database.Cursor) = TodoItem(
        id = c.getString(c.getColumnIndexOrThrow("id")),
        title = c.getString(c.getColumnIndexOrThrow("title")),
        status = c.getString(c.getColumnIndexOrThrow("status")),
        priority = c.getString(c.getColumnIndexOrThrow("priority")),
        dueDate = c.getString(c.getColumnIndexOrThrow("due_date")),
        category = c.getString(c.getColumnIndexOrThrow("category")),
        sourceDoc = c.getString(c.getColumnIndexOrThrow("source_doc")),
        notes = c.getString(c.getColumnIndexOrThrow("notes")),
        calendarEventId = if (c.isNull(c.getColumnIndexOrThrow("calendar_event_id"))) null else c.getString(c.getColumnIndexOrThrow("calendar_event_id")),
        updatedAtMs = c.getLong(c.getColumnIndexOrThrow("updated_at_ms"))
    )
}

class CalendarRepository(
    private val dbHelper: AgentDatabase,
    private val undo: UndoRepository,
    private val workspaceRoot: File
) {
    private val isoFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")
    private val icsFmt = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")

    fun create(title: String, startIso: String, durationMin: Int = 60, location: String = "", description: String = "", source: String = "local", lang: String = "de"): Triple<Boolean, CalendarEventItem?, String> {
        val start = Reconciler.parseDateTime(startIso)
            ?: return Triple(false, null, "Invalid startIso '$startIso' (YYYY-MM-DD HH:MM)")
        val dur = durationMin.coerceIn(5, 1440)
        val end = start.plusMinutes(dur.toLong())
        val conflicts = listAll().filter { ev ->
            val es = Reconciler.parseDateTime(ev.startIso) ?: return@filter false
            val ee = Reconciler.parseDateTime(ev.endIso) ?: return@filter false
            start.isBefore(ee) && end.isAfter(es)
        }
        val id = UUID.randomUUID().toString().take(8)
        val uid = "$id@androaiagent.local"
        val now = System.currentTimeMillis()
        val sStr = start.format(isoFmt)
        val eStr = end.format(isoFmt)
        val cv = ContentValues().apply {
            put("id", id)
            put("uid", uid)
            put("title", title.trim())
            put("start_iso", sStr)
            put("end_iso", eStr)
            put("location", location.trim())
            put("description", description.trim())
            put("source", source)
            put("created_at_ms", now)
            put("updated_at_ms", now)
        }
        dbHelper.writableDatabase.insert("calendar_events", null, cv)
        undo.record("event_create", "Termin '${title.trim()}' entfernt", "Removed event '${title.trim()}'", JSONObject().put("event_id", id))
        exportIcs()
        val item = CalendarEventItem(id, uid, title.trim(), sStr, eStr, location.trim(), description.trim(), source)
        var msg = I18n.t(lang, "event_created_ok", "title" to item.title, "start" to sStr.replace('T', ' '), "end" to eStr.takeLast(5), "id" to id)
        if (conflicts.isNotEmpty()) {
            msg += "\n⚠ " + I18n.t(lang, "event_conflict", "conflicts" to conflicts.joinToString { it.title })
        }
        return Triple(true, item, msg)
    }

    fun listAll(): List<CalendarEventItem> {
        val out = mutableListOf<CalendarEventItem>()
        dbHelper.readableDatabase.rawQuery("SELECT * FROM calendar_events ORDER BY start_iso ASC", null).use { c ->
            while (c.moveToNext()) out.add(read(c))
        }
        return out
    }

    fun listUpcoming(daysAhead: Int = 14): List<CalendarEventItem> {
        val start = LocalDate.now().atStartOfDay()
        val end = start.plusDays(daysAhead.coerceIn(1, 365).toLong())
        return listAll().filter { ev ->
            val es = Reconciler.parseDateTime(ev.startIso) ?: return@filter false
            !es.isBefore(start) && !es.isAfter(end)
        }
    }

    fun resolve(ref: String): CalendarEventItem? {
        val r = ref.trim().lowercase()
        return listAll().firstOrNull { it.id.lowercase() == r || it.title.lowercase() == r }
            ?: listAll().firstOrNull { it.title.lowercase().contains(r) }
    }

    fun delete(ref: String, lang: String): Triple<Boolean, CalendarEventItem?, String> {
        val ev = resolve(ref) ?: return Triple(false, null, I18n.t(lang, "event_not_found", "ref" to ref))
        val snap = JSONObject().put("id", ev.id).put("uid", ev.uid).put("title", ev.title)
            .put("start_iso", ev.startIso).put("end_iso", ev.endIso).put("location", ev.location)
            .put("description", ev.description).put("source", ev.source)
        dbHelper.writableDatabase.delete("calendar_events", "id = ?", arrayOf(ev.id))
        undo.record("event_delete", "Termin '${ev.title}' wiederhergestellt", "Restored event '${ev.title}'", snap)
        exportIcs()
        return Triple(true, ev, I18n.t(lang, "event_deleted_ok", "title" to ev.title))
    }

    fun hardDelete(id: String) {
        dbHelper.writableDatabase.delete("calendar_events", "id = ?", arrayOf(id))
        exportIcs()
    }

    fun restoreSnapshot(snap: JSONObject) {
        val cv = ContentValues().apply {
            put("id", snap.getString("id"))
            put("uid", snap.getString("uid"))
            put("title", snap.getString("title"))
            put("start_iso", snap.getString("start_iso"))
            put("end_iso", snap.getString("end_iso"))
            put("location", snap.optString("location", ""))
            put("description", snap.optString("description", ""))
            put("source", snap.optString("source", "local"))
            put("created_at_ms", System.currentTimeMillis())
            put("updated_at_ms", System.currentTimeMillis())
        }
        dbHelper.writableDatabase.insertWithOnConflict("calendar_events", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
        exportIcs()
    }

    fun exportIcs(filename: String = "schedule.ics"): File {
        val dir = File(workspaceRoot, "calendar").apply { mkdirs() }
        val safe = FileSandbox.resolveSafe(workspaceRoot, "calendar/${File(filename).name}")
        val sb = StringBuilder()
            .append("BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//AndroAIAgent//Xiaomi 14T Pro//DE\r\n")
        val stamp = LocalDateTime.now().format(icsFmt)
        for (ev in listAll()) {
            val s = Reconciler.parseDateTime(ev.startIso) ?: continue
            val e = Reconciler.parseDateTime(ev.endIso) ?: continue
            sb.append("BEGIN:VEVENT\r\nUID:${ev.uid}\r\nDTSTAMP:$stamp\r\n")
            sb.append("DTSTART:${s.format(icsFmt)}\r\nDTEND:${e.format(icsFmt)}\r\n")
            sb.append("SUMMARY:${ev.title.replace("\n", " ")}\r\n")
            if (ev.location.isNotBlank()) sb.append("LOCATION:${ev.location.replace("\n", " ")}\r\n")
            if (ev.description.isNotBlank()) sb.append("DESCRIPTION:${ev.description.replace("\n", "\\n")}\r\n")
            sb.append("END:VEVENT\r\n")
        }
        sb.append("END:VCALENDAR\r\n")
        runCatching { safe.writeText(sb.toString(), Charsets.UTF_8) }
        return safe
    }

    private fun read(c: android.database.Cursor) = CalendarEventItem(
        id = c.getString(c.getColumnIndexOrThrow("id")),
        uid = c.getString(c.getColumnIndexOrThrow("uid")),
        title = c.getString(c.getColumnIndexOrThrow("title")),
        startIso = c.getString(c.getColumnIndexOrThrow("start_iso")),
        endIso = c.getString(c.getColumnIndexOrThrow("end_iso")),
        location = c.getString(c.getColumnIndexOrThrow("location")),
        description = c.getString(c.getColumnIndexOrThrow("description")),
        source = c.getString(c.getColumnIndexOrThrow("source"))
    )
}

class CronRepository(private val dbHelper: AgentDatabase, private val undo: UndoRepository) {
    private val zone = ZoneId.systemDefault()

    fun create(name: String, schedule: String, actionType: String, payload: String, lang: String): Triple<Boolean, CronJobItem?, String> {
        if (actionType !in CronParser.ALLOWED_ACTIONS) {
            return Triple(false, null, "Unsupported action: $actionType")
        }
        val nextDt = try {
            CronParser.nextRun(schedule)
        } catch (e: Exception) {
            return Triple(false, null, e.message ?: "Invalid cron schedule")
        }
        val nextMs = nextDt.atZone(zone).toInstant().toEpochMilli()
        val id = UUID.randomUUID().toString().take(8)
        val now = System.currentTimeMillis()
        val cv = ContentValues().apply {
            put("id", id)
            put("name", name.trim())
            put("schedule", schedule.trim())
            put("action_type", actionType)
            put("payload", payload.trim())
            put("lang", lang)
            put("enabled", 1)
            put("next_run_ms", nextMs)
            putNull("last_run_ms")
            put("last_status", "")
            put("created_at_ms", now)
        }
        dbHelper.writableDatabase.insert("cron_jobs", null, cv)
        undo.record("cron_create", "Cronjob '${name.trim()}' entfernt", "Removed cron job '${name.trim()}'", JSONObject().put("job_id", id))
        val item = CronJobItem(id, name.trim(), schedule.trim(), actionType, payload.trim(), lang, true, nextMs, null, "")
        val nextStr = nextDt.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
        return Triple(true, item, I18n.t(lang, "cron_created_ok", "name" to item.name, "schedule" to item.schedule, "action" to actionType, "next" to nextStr))
    }

    fun list(): List<CronJobItem> {
        val out = mutableListOf<CronJobItem>()
        dbHelper.readableDatabase.rawQuery("SELECT * FROM cron_jobs ORDER BY next_run_ms ASC", null).use { c ->
            while (c.moveToNext()) out.add(read(c))
        }
        return out
    }

    fun dueJobs(): List<CronJobItem> {
        val now = System.currentTimeMillis()
        return list().filter { it.enabled && it.nextRunMs <= now }
    }

    fun markExecuted(job: CronJobItem, status: String) {
        val now = System.currentTimeMillis()
        val nextMs = runCatching { CronParser.nextRun(job.schedule).atZone(zone).toInstant().toEpochMilli() }
            .getOrDefault(now + 3_600_000L)
        val cv = ContentValues().apply {
            put("last_run_ms", now)
            put("last_status", status.take(260))
            put("next_run_ms", nextMs)
        }
        dbHelper.writableDatabase.update("cron_jobs", cv, "id = ?", arrayOf(job.id))
    }

    fun toggle(ref: String, enabled: Boolean, lang: String): Triple<Boolean, CronJobItem?, String> {
        val job = resolve(ref) ?: return Triple(false, null, I18n.t(lang, "cron_not_found", "ref" to ref))
        val nextMs = if (enabled) CronParser.nextRun(job.schedule).atZone(zone).toInstant().toEpochMilli() else job.nextRunMs
        val cv = ContentValues().apply {
            put("enabled", if (enabled) 1 else 0)
            put("next_run_ms", nextMs)
        }
        dbHelper.writableDatabase.update("cron_jobs", cv, "id = ?", arrayOf(job.id))
        val st = if (lang == "de") (if (enabled) "aktiv" else "pausiert") else (if (enabled) "enabled" else "paused")
        return Triple(true, job.copy(enabled = enabled, nextRunMs = nextMs), I18n.t(lang, "cron_toggled_ok", "name" to job.name, "state" to st))
    }

    fun delete(ref: String, lang: String): Triple<Boolean, CronJobItem?, String> {
        val job = resolve(ref) ?: return Triple(false, null, I18n.t(lang, "cron_not_found", "ref" to ref))
        val snap = JSONObject().put("id", job.id).put("name", job.name).put("schedule", job.schedule)
            .put("action_type", job.actionType).put("payload", job.payload).put("lang", job.lang)
            .put("enabled", job.enabled).put("next_run_ms", job.nextRunMs)
        dbHelper.writableDatabase.delete("cron_jobs", "id = ?", arrayOf(job.id))
        undo.record("cron_delete", "Cronjob '${job.name}' wiederhergestellt", "Restored cron job '${job.name}'", snap)
        return Triple(true, job, I18n.t(lang, "cron_deleted_ok", "name" to job.name))
    }

    fun resolve(ref: String): CronJobItem? {
        val r = ref.trim().lowercase()
        return list().firstOrNull { it.id.lowercase() == r || it.name.lowercase() == r }
            ?: list().firstOrNull { it.name.lowercase().contains(r) }
    }

    fun hardDelete(id: String) {
        dbHelper.writableDatabase.delete("cron_jobs", "id = ?", arrayOf(id))
    }

    fun restoreSnapshot(snap: JSONObject) {
        val cv = ContentValues().apply {
            put("id", snap.getString("id"))
            put("name", snap.getString("name"))
            put("schedule", snap.getString("schedule"))
            put("action_type", snap.getString("action_type"))
            put("payload", snap.optString("payload", ""))
            put("lang", snap.optString("lang", "de"))
            put("enabled", if (snap.optBoolean("enabled", true)) 1 else 0)
            put("next_run_ms", snap.getLong("next_run_ms"))
            put("last_status", "")
            put("created_at_ms", System.currentTimeMillis())
        }
        dbHelper.writableDatabase.insertWithOnConflict("cron_jobs", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
    }

    private fun read(c: android.database.Cursor) = CronJobItem(
        id = c.getString(c.getColumnIndexOrThrow("id")),
        name = c.getString(c.getColumnIndexOrThrow("name")),
        schedule = c.getString(c.getColumnIndexOrThrow("schedule")),
        actionType = c.getString(c.getColumnIndexOrThrow("action_type")),
        payload = c.getString(c.getColumnIndexOrThrow("payload")),
        lang = c.getString(c.getColumnIndexOrThrow("lang")),
        enabled = c.getInt(c.getColumnIndexOrThrow("enabled")) == 1,
        nextRunMs = c.getLong(c.getColumnIndexOrThrow("next_run_ms")),
        lastRunMs = if (c.isNull(c.getColumnIndexOrThrow("last_run_ms"))) null else c.getLong(c.getColumnIndexOrThrow("last_run_ms")),
        lastStatus = c.getString(c.getColumnIndexOrThrow("last_status"))
    )
}

class DocumentRepository(private val dbHelper: AgentDatabase) {
    fun upsert(filename: String, content: String, filePath: String = ""): DocumentItem {
        val rel = "documents/${FileSandbox.sanitizeSlug(filename.substringBeforeLast('.'), "doc")}.${filename.substringAfterLast('.', "txt")}"
        val trimmed = content.take(60_000)
        val hints = DateExtractor.extract(trimmed)
        val arr = JSONArray()
        hints.forEach { h -> arr.put(JSONObject().put("date", h.date).put("line", h.line).put("kind", h.kind)) }

        val existing = list().firstOrNull { it.relPath == rel }
        val id = existing?.id ?: UUID.randomUUID().toString().take(8)
        val title = filename.substringBeforeLast('.').replace('_', ' ').replace('-', ' ').trim().ifEmpty { filename }
        val ext = "." + filename.substringAfterLast('.', "txt").lowercase()
        val now = System.currentTimeMillis()
        val cv = ContentValues().apply {
            put("id", id)
            put("rel_path", rel)
            put("file_path", filePath)
            put("title", title)
            put("ext", ext)
            put("size_bytes", trimmed.toByteArray(Charsets.UTF_8).size)
            put("content", trimmed)
            put("extracted_dates_json", arr.toString())
            put("ingested_at_ms", now)
        }
        dbHelper.writableDatabase.insertWithOnConflict("documents", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
        if (dbHelper.ftsTableType != "none") {
            runCatching {
                dbHelper.writableDatabase.delete("documents_fts", "id = ?", arrayOf(id))
                val fcv = ContentValues().apply {
                    put("id", id); put("title", title); put("rel_path", rel); put("content", trimmed)
                }
                dbHelper.writableDatabase.insert("documents_fts", null, fcv)
            }
        }
        return DocumentItem(id, rel, filePath, title, ext, trimmed, arr.toString(), now)
    }

    fun list(limit: Int = 30): List<DocumentItem> {
        val out = mutableListOf<DocumentItem>()
        dbHelper.readableDatabase.rawQuery("SELECT * FROM documents ORDER BY ingested_at_ms DESC LIMIT ?", arrayOf(limit.toString())).use { c ->
            while (c.moveToNext()) out.add(read(c))
        }
        return out
    }

    fun search(query: String, limit: Int = 8): List<DocumentItem> {
        val q = query.trim()
        if (q.isEmpty()) return list(limit)
        if (dbHelper.ftsTableType != "none") {
            val tokens = Regex("[a-zA-Z0-9äöüÄÖÜß]+").findAll(q).map { "\"${it.value}\"*" }.take(6).toList()
            if (tokens.isNotEmpty()) {
                val out = mutableListOf<DocumentItem>()
                runCatching {
                    dbHelper.readableDatabase.rawQuery(
                        "SELECT d.* FROM documents_fts JOIN documents d ON d.id = documents_fts.id WHERE documents_fts MATCH ? LIMIT ?",
                        arrayOf(tokens.joinToString(" OR "), limit.toString())
                    ).use { c -> while (c.moveToNext()) out.add(read(c)) }
                }
                if (out.isNotEmpty()) return out
            }
        }
        val like = "%$q%"
        val out = mutableListOf<DocumentItem>()
        dbHelper.readableDatabase.rawQuery(
            "SELECT * FROM documents WHERE title LIKE ? OR content LIKE ? OR rel_path LIKE ? LIMIT ?",
            arrayOf(like, like, like, limit.toString())
        ).use { c -> while (c.moveToNext()) out.add(read(c)) }
        return out
    }

    fun allDeadlines(): List<DocDeadlineItem> {
        val out = mutableListOf<DocDeadlineItem>()
        for (doc in list(50)) {
            val arr = runCatching { JSONArray(doc.extractedDatesJson) }.getOrDefault(JSONArray())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                out.add(DocDeadlineItem(doc.id, doc.title, doc.relPath, o.optString("date"), o.optString("kind"), o.optString("line")))
            }
        }
        return out.sortedWith(compareBy({ it.date.isBlank() }, { it.date }))
    }

    private fun read(c: android.database.Cursor) = DocumentItem(
        id = c.getString(c.getColumnIndexOrThrow("id")),
        relPath = c.getString(c.getColumnIndexOrThrow("rel_path")),
        filePath = c.getString(c.getColumnIndexOrThrow("file_path")),
        title = c.getString(c.getColumnIndexOrThrow("title")),
        ext = c.getString(c.getColumnIndexOrThrow("ext")),
        content = c.getString(c.getColumnIndexOrThrow("content")),
        extractedDatesJson = c.getString(c.getColumnIndexOrThrow("extracted_dates_json")),
        ingestedAtMs = c.getLong(c.getColumnIndexOrThrow("ingested_at_ms"))
    )
}

class HabitRepository(private val dbHelper: AgentDatabase, private val undo: UndoRepository) {
    fun add(name: String, frequency: String = "daily", targetCount: Int = 1): HabitItem {
        val id = UUID.randomUUID().toString().take(8)
        val cv = ContentValues().apply {
            put("id", id)
            put("name", name.trim())
            put("frequency", if (frequency == "weekly") "weekly" else "daily")
            put("target_count", targetCount.coerceIn(1, 20))
            put("streak", 0)
            put("last_done_date", "")
            put("created_at_ms", System.currentTimeMillis())
        }
        dbHelper.writableDatabase.insertWithOnConflict("habits", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
        undo.record("habit_add", "Gewohnheit '${name.trim()}' entfernt", "Removed habit '${name.trim()}'", JSONObject().put("habit_id", id))
        return HabitItem(id, name.trim(), frequency, targetCount, 0, "")
    }

    fun checkIn(ref: String, lang: String): Pair<Boolean, String> {
        val r = ref.trim().lowercase()
        val habit = list().firstOrNull { it.id.lowercase() == r || it.name.lowercase().contains(r) }
            ?: return false to I18n.t(lang, "habit_none")
        val today = LocalDate.now().toString()
        val yesterday = LocalDate.now().minusDays(1).toString()
        val newStreak = when (habit.lastDoneDate) {
            today -> habit.streak
            yesterday -> habit.streak + 1
            else -> 1
        }
        val cv = ContentValues().apply {
            put("streak", newStreak)
            put("last_done_date", today)
        }
        dbHelper.writableDatabase.update("habits", cv, "id = ?", arrayOf(habit.id))
        val lcv = ContentValues().apply {
            put("id", UUID.randomUUID().toString().take(8))
            put("habit_id", habit.id)
            put("done_date", today)
            put("created_at_ms", System.currentTimeMillis())
        }
        dbHelper.writableDatabase.insert("habit_logs", null, lcv)
        return true to I18n.t(lang, "habit_done_ok", "name" to habit.name, "streak" to newStreak)
    }

    fun list(): List<HabitItem> {
        val out = mutableListOf<HabitItem>()
        dbHelper.readableDatabase.rawQuery("SELECT * FROM habits ORDER BY created_at_ms DESC", null).use { c ->
            while (c.moveToNext()) {
                out.add(HabitItem(
                    c.getString(c.getColumnIndexOrThrow("id")),
                    c.getString(c.getColumnIndexOrThrow("name")),
                    c.getString(c.getColumnIndexOrThrow("frequency")),
                    c.getInt(c.getColumnIndexOrThrow("target_count")),
                    c.getInt(c.getColumnIndexOrThrow("streak")),
                    c.getString(c.getColumnIndexOrThrow("last_done_date"))
                ))
            }
        }
        return out
    }

    fun hardDelete(id: String) {
        dbHelper.writableDatabase.delete("habits", "id = ?", arrayOf(id))
    }
}

class MemoryRepository(private val dbHelper: AgentDatabase, private val undo: UndoRepository) {
    fun set(key: String, value: String, tags: String = ""): MemoryItem {
        val existing = get(key)
        val snap = JSONObject().put("key", key.trim()).put("prev_value", existing?.value ?: "").put("prev_tags", existing?.tags ?: "")
        undo.record("memory_set", "Erinnerung '$key' zurückgesetzt", "Reverted memory '$key'", snap)
        return setRaw(key, value, tags)
    }

    fun setRaw(key: String, value: String, tags: String = ""): MemoryItem {
        val k = key.trim().take(80)
        val v = value.trim().take(400)
        val now = System.currentTimeMillis()
        val cv = ContentValues().apply {
            put("key", k)
            put("value", v)
            put("tags", tags.trim())
            put("updated_at_ms", now)
        }
        dbHelper.writableDatabase.insertWithOnConflict("memories", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
        return MemoryItem(k, v, tags.trim(), now)
    }

    fun get(key: String): MemoryItem? {
        dbHelper.readableDatabase.rawQuery("SELECT * FROM memories WHERE key = ?", arrayOf(key.trim())).use { c ->
            return if (c.moveToFirst()) read(c) else null
        }
    }

    fun list(limit: Int = 30): List<MemoryItem> {
        val out = mutableListOf<MemoryItem>()
        dbHelper.readableDatabase.rawQuery("SELECT * FROM memories ORDER BY updated_at_ms DESC LIMIT ?", arrayOf(limit.toString())).use { c ->
            while (c.moveToNext()) out.add(read(c))
        }
        return out
    }

    fun search(query: String): List<MemoryItem> {
        val q = "%${query.trim()}%"
        val out = mutableListOf<MemoryItem>()
        dbHelper.readableDatabase.rawQuery("SELECT * FROM memories WHERE key LIKE ? OR value LIKE ? OR tags LIKE ? ORDER BY updated_at_ms DESC", arrayOf(q, q, q)).use { c ->
            while (c.moveToNext()) out.add(read(c))
        }
        return out
    }

    fun delete(key: String) {
        dbHelper.writableDatabase.delete("memories", "key = ?", arrayOf(key.trim()))
    }

    private fun read(c: android.database.Cursor) = MemoryItem(
        c.getString(c.getColumnIndexOrThrow("key")),
        c.getString(c.getColumnIndexOrThrow("value")),
        c.getString(c.getColumnIndexOrThrow("tags")),
        c.getLong(c.getColumnIndexOrThrow("updated_at_ms"))
    )
}

class ChatRepository(private val dbHelper: AgentDatabase) {
    fun ensureDefaultSession(): ChatSessionItem {
        val existing = listSessions()
        if (existing.isNotEmpty()) return existing.first()
        val now = System.currentTimeMillis()
        val cv = ContentValues().apply {
            put("id", "default")
            put("title", "Hauptchat")
            put("pinned", 0)
            put("model_hint", "")
            put("created_at_ms", now)
            put("updated_at_ms", now)
        }
        dbHelper.writableDatabase.insertWithOnConflict("chat_sessions", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_IGNORE)
        return ChatSessionItem("default", "Hauptchat", false, "", "", 0, now, now)
    }

    fun listSessions(): List<ChatSessionItem> {
        val db = dbHelper.readableDatabase
        val out = mutableListOf<ChatSessionItem>()
        db.rawQuery(
            """
            SELECT s.id, s.title, s.pinned, s.model_hint, s.created_at_ms, s.updated_at_ms,
                   (SELECT COUNT(*) FROM chat_messages m WHERE m.session_id = s.id) AS msg_count,
                   (SELECT m.text FROM chat_messages m WHERE m.session_id = s.id ORDER BY m.created_at_ms DESC LIMIT 1) AS last_text
            FROM chat_sessions s
            ORDER BY s.pinned DESC, s.updated_at_ms DESC
            """.trimIndent(),
            null
        ).use { c ->
            while (c.moveToNext()) {
                val rawPreview = c.getString(c.getColumnIndexOrThrow("last_text")) ?: ""
                val cleanPreview = rawPreview.replace('\n', ' ').trim().take(72)
                out.add(
                    ChatSessionItem(
                        id = c.getString(c.getColumnIndexOrThrow("id")),
                        title = c.getString(c.getColumnIndexOrThrow("title")),
                        pinned = c.getInt(c.getColumnIndexOrThrow("pinned")) != 0,
                        modelHint = c.getString(c.getColumnIndexOrThrow("model_hint")),
                        preview = cleanPreview,
                        messageCount = c.getInt(c.getColumnIndexOrThrow("msg_count")),
                        createdAtMs = c.getLong(c.getColumnIndexOrThrow("created_at_ms")),
                        updatedAtMs = c.getLong(c.getColumnIndexOrThrow("updated_at_ms"))
                    )
                )
            }
        }
        return out
    }

    fun createSession(title: String = "Neuer Chat", modelHint: String = ""): ChatSessionItem {
        val id = UUID.randomUUID().toString().take(8)
        val now = System.currentTimeMillis()
        val safeTitle = title.trim().ifBlank { "Neuer Chat" }.take(60)
        val cv = ContentValues().apply {
            put("id", id)
            put("title", safeTitle)
            put("pinned", 0)
            put("model_hint", modelHint.take(60))
            put("created_at_ms", now)
            put("updated_at_ms", now)
        }
        dbHelper.writableDatabase.insert("chat_sessions", null, cv)
        return ChatSessionItem(id, safeTitle, false, modelHint.take(60), "", 0, now, now)
    }

    fun renameSession(sessionId: String, title: String) {
        val safe = title.trim().ifBlank { "Chat" }.take(60)
        val cv = ContentValues().apply {
            put("title", safe)
            put("updated_at_ms", System.currentTimeMillis())
        }
        dbHelper.writableDatabase.update("chat_sessions", cv, "id = ?", arrayOf(sessionId))
    }

    fun togglePinSession(sessionId: String) {
        val db = dbHelper.writableDatabase
        val cur = db.rawQuery("SELECT pinned FROM chat_sessions WHERE id = ?", arrayOf(sessionId)).use { c ->
            if (c.moveToFirst()) c.getInt(0) else return
        }
        val cv = ContentValues().apply {
            put("pinned", if (cur == 0) 1 else 0)
        }
        db.update("chat_sessions", cv, "id = ?", arrayOf(sessionId))
    }

    fun deleteSession(sessionId: String) {
        val db = dbHelper.writableDatabase
        db.delete("chat_messages", "session_id = ?", arrayOf(sessionId))
        db.delete("chat_sessions", "id = ?", arrayOf(sessionId))
        ensureDefaultSession()
    }

    fun touchSession(sessionId: String, autoTitleFromPrompt: String? = null, modelHint: String? = null) {
        val db = dbHelper.writableDatabase
        val now = System.currentTimeMillis()
        val row = db.rawQuery(
            "SELECT title, (SELECT COUNT(*) FROM chat_messages m WHERE m.session_id = chat_sessions.id) FROM chat_sessions WHERE id = ?",
            arrayOf(sessionId)
        ).use { c -> if (c.moveToFirst()) c.getString(0) to c.getInt(1) else null }

        if (row == null) {
            val cv = ContentValues().apply {
                put("id", sessionId)
                put("title", autoTitleFromPrompt?.replace('\n', ' ')?.trim()?.take(42)?.ifBlank { "Chat" } ?: "Chat")
                put("pinned", 0)
                put("model_hint", modelHint.orEmpty().take(60))
                put("created_at_ms", now)
                put("updated_at_ms", now)
            }
            db.insertWithOnConflict("chat_sessions", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_IGNORE)
            return
        }

        val (curTitle, msgCount) = row
        val cv = ContentValues().apply {
            put("updated_at_ms", now)
            if (!modelHint.isNullOrBlank()) put("model_hint", modelHint.take(60))
            val shouldAutoTitle = !autoTitleFromPrompt.isNullOrBlank() &&
                (curTitle == "Neuer Chat" || (curTitle == "Hauptchat" && msgCount <= 1))
            if (shouldAutoTitle) {
                val cleanTitle = autoTitleFromPrompt!!.replace('\n', ' ').trim().take(42)
                if (cleanTitle.isNotEmpty()) put("title", cleanTitle)
            }
        }
        db.update("chat_sessions", cv, "id = ?", arrayOf(sessionId))
    }

    fun append(role: String, text: String, trace: List<String> = emptyList(), sessionId: String = "default", imagePath: String = "") {
        val cleanSession = sessionId.ifBlank { "default" }
        touchSession(cleanSession, autoTitleFromPrompt = if (role == "user") text else null)
        val cv = ContentValues().apply {
            put("id", UUID.randomUUID().toString().take(10))
            put("session_id", cleanSession)
            put("role", role)
            put("text", text.take(8000))
            put("trace_json", JSONArray(trace).toString())
            put("image_path", imagePath)
            put("created_at_ms", System.currentTimeMillis())
        }
        dbHelper.writableDatabase.insert("chat_messages", null, cv)
    }

    fun list(limit: Int = 80, sessionId: String? = null): List<ChatMessageItem> {
        val out = mutableListOf<ChatMessageItem>()
        val query = if (sessionId != null) {
            "SELECT * FROM chat_messages WHERE session_id = ? ORDER BY created_at_ms ASC LIMIT ?"
        } else {
            "SELECT * FROM chat_messages ORDER BY created_at_ms ASC LIMIT ?"
        }
        val args = if (sessionId != null) arrayOf(sessionId, limit.toString()) else arrayOf(limit.toString())
        dbHelper.readableDatabase.rawQuery(query, args).use { c ->
            val sidIdx = c.getColumnIndex("session_id")
            val imgIdx = c.getColumnIndex("image_path")
            while (c.moveToNext()) {
                val arr = runCatching { JSONArray(c.getString(c.getColumnIndexOrThrow("trace_json"))) }.getOrDefault(JSONArray())
                val tr = (0 until arr.length()).map { arr.optString(it) }
                out.add(
                    ChatMessageItem(
                        id = c.getString(c.getColumnIndexOrThrow("id")),
                        role = c.getString(c.getColumnIndexOrThrow("role")),
                        text = c.getString(c.getColumnIndexOrThrow("text")),
                        trace = tr,
                        createdAtMs = c.getLong(c.getColumnIndexOrThrow("created_at_ms")),
                        sessionId = if (sidIdx >= 0) c.getString(sidIdx) ?: "default" else "default",
                        imagePath = if (imgIdx >= 0) c.getString(imgIdx) ?: "" else ""
                    )
                )
            }
        }
        return out
    }

    fun clear(sessionId: String? = null) {
        if (sessionId != null) {
            dbHelper.writableDatabase.delete("chat_messages", "session_id = ?", arrayOf(sessionId))
            touchSession(sessionId)
        } else {
            dbHelper.writableDatabase.delete("chat_messages", null, null)
        }
    }
}

data class LocalModelItem(
    val id: String,
    val repoId: String,
    val filename: String,
    val displayName: String,
    val filePath: String,
    val sizeBytes: Long,
    val quant: String,
    val lastPpTps: Double,
    val lastTgTps: Double,
    val createdAtMs: Long
) {
    val sizeGb: Double get() = sizeBytes / 1_073_741_824.0
}

class ModelRepository(private val dbHelper: AgentDatabase) {
    fun upsert(
        repoId: String,
        filename: String,
        displayName: String,
        filePath: String,
        sizeBytes: Long,
        quant: String
    ): LocalModelItem {
        val existing = getByPath(filePath)
        val id = existing?.id ?: UUID.randomUUID().toString().take(8)
        val now = existing?.createdAtMs ?: System.currentTimeMillis()
        val cv = ContentValues().apply {
            put("id", id)
            put("repo_id", repoId)
            put("filename", filename)
            put("display_name", displayName.ifBlank { filename.removeSuffix(".gguf") })
            put("file_path", filePath)
            put("size_bytes", sizeBytes)
            put("quant", quant.ifBlank { "GGUF" })
            put("last_pp_tps", existing?.lastPpTps ?: 0.0)
            put("last_tg_tps", existing?.lastTgTps ?: 0.0)
            put("created_at_ms", now)
        }
        dbHelper.writableDatabase.insertWithOnConflict(
            "local_models", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE
        )
        return LocalModelItem(
            id = id,
            repoId = repoId,
            filename = filename,
            displayName = displayName.ifBlank { filename.removeSuffix(".gguf") },
            filePath = filePath,
            sizeBytes = sizeBytes,
            quant = quant.ifBlank { "GGUF" },
            lastPpTps = existing?.lastPpTps ?: 0.0,
            lastTgTps = existing?.lastTgTps ?: 0.0,
            createdAtMs = now
        )
    }

    fun list(): List<LocalModelItem> {
        val out = mutableListOf<LocalModelItem>()
        dbHelper.readableDatabase.rawQuery("SELECT * FROM local_models ORDER BY created_at_ms DESC", null).use { c ->
            while (c.moveToNext()) out.add(read(c))
        }
        return out
    }

    fun getByPath(filePath: String): LocalModelItem? {
        dbHelper.readableDatabase.rawQuery("SELECT * FROM local_models WHERE file_path = ? LIMIT 1", arrayOf(filePath)).use { c ->
            return if (c.moveToFirst()) read(c) else null
        }
    }

    fun updateBenchmark(filePath: String, ppTps: Double, tgTps: Double) {
        val cv = ContentValues().apply {
            put("last_pp_tps", ppTps)
            put("last_tg_tps", tgTps)
        }
        dbHelper.writableDatabase.update("local_models", cv, "file_path = ?", arrayOf(filePath))
    }

    fun delete(id: String): LocalModelItem? {
        val item = list().firstOrNull { it.id == id } ?: return null
        dbHelper.writableDatabase.delete("local_models", "id = ?", arrayOf(id))
        runCatching { File(item.filePath).delete() }
        return item
    }

    fun pruneMissingFiles() {
        for (item in list()) {
            if (!File(item.filePath).exists()) {
                dbHelper.writableDatabase.delete("local_models", "id = ?", arrayOf(item.id))
            }
        }
    }

    private fun read(c: android.database.Cursor) = LocalModelItem(
        id = c.getString(c.getColumnIndexOrThrow("id")),
        repoId = c.getString(c.getColumnIndexOrThrow("repo_id")),
        filename = c.getString(c.getColumnIndexOrThrow("filename")),
        displayName = c.getString(c.getColumnIndexOrThrow("display_name")),
        filePath = c.getString(c.getColumnIndexOrThrow("file_path")),
        sizeBytes = c.getLong(c.getColumnIndexOrThrow("size_bytes")),
        quant = c.getString(c.getColumnIndexOrThrow("quant")),
        lastPpTps = c.getDouble(c.getColumnIndexOrThrow("last_pp_tps")),
        lastTgTps = c.getDouble(c.getColumnIndexOrThrow("last_tg_tps")),
        createdAtMs = c.getLong(c.getColumnIndexOrThrow("created_at_ms"))
    )
}

class AgentRepositories(
    val db: AgentDatabase,
    val workspaceRoot: File
) : AgentPersistenceHooks {
    val audit = AuditRepository(db)
    val undo = UndoRepository(db)
    val timers = TimerRepository(db, undo)
    val notes = NoteRepository(db, undo, workspaceRoot)
    val todos = TodoRepository(db, undo, workspaceRoot)
    val calendar = CalendarRepository(db, undo, workspaceRoot)
    val cron = CronRepository(db, undo)
    val docs = DocumentRepository(db)
    val habits = HabitRepository(db, undo)
    val memory = MemoryRepository(db, undo)
    val chat = ChatRepository(db)
    val models = ModelRepository(db)
    val coEditHistory = DocumentHistory(workspaceRoot)

    override fun getIdempotency(executionId: String): ToolResult? {
        db.readableDatabase.rawQuery("SELECT result_json FROM idempotency WHERE execution_id = ?", arrayOf(executionId)).use { c ->
            if (!c.moveToFirst()) return null
            val o = runCatching { JSONObject(c.getString(0)) }.getOrNull() ?: return null
            return ToolResult(o.optBoolean("ok"), o.optString("summary"), undoId = o.optString("undo_id").ifBlank { null }, tainted = o.optBoolean("tainted"))
        }
    }

    override fun putIdempotency(executionId: String, toolName: String, result: ToolResult) {
        val obj = JSONObject()
            .put("ok", result.ok)
            .put("summary", result.summary)
            .put("undo_id", result.undoId ?: "")
            .put("tainted", result.tainted)
        val cv = ContentValues().apply {
            put("execution_id", executionId)
            put("tool_name", toolName)
            put("result_json", obj.toString())
            put("created_at_ms", System.currentTimeMillis())
        }
        db.writableDatabase.insertWithOnConflict("idempotency", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
    }

    override fun logAudit(
        sessionId: String, userPrompt: String, model: String, toolName: String,
        argsJson: String, policyDecision: String, approved: Boolean, resultSummary: String, undoId: String?
    ) {
        audit.log(sessionId, userPrompt, model, toolName, argsJson, policyDecision, approved, resultSummary, undoId)
    }

    override fun createTask(goal: String, lang: String, maxSteps: Int): SavedTaskState {
        val id = UUID.randomUUID().toString().take(8)
        val now = System.currentTimeMillis()
        val cv = ContentValues().apply {
            put("id", id); put("goal", goal); put("lang", lang); put("status", "running")
            put("step", 0); put("max_steps", maxSteps); put("state_json", "{}"); put("last_reply", ""); put("error", "")
            put("created_at_ms", now); put("updated_at_ms", now)
        }
        db.writableDatabase.insert("tasks", null, cv)
        return SavedTaskState(id, goal, lang, "running", 0, maxSteps, "{}", "", "", now)
    }

    override fun saveTask(taskId: String, status: String, step: Int, stateJson: String, lastReply: String, error: String) {
        val cv = ContentValues().apply {
            put("status", status); put("step", step); put("state_json", stateJson)
            put("last_reply", lastReply.take(1000)); put("error", error.take(400))
            put("updated_at_ms", System.currentTimeMillis())
        }
        db.writableDatabase.update("tasks", cv, "id = ?", arrayOf(taskId))
    }

    override fun updateTaskMaxSteps(taskId: String, maxSteps: Int) {
        val cv = ContentValues().apply {
            put("max_steps", maxSteps.coerceIn(1, 200))
            put("updated_at_ms", System.currentTimeMillis())
        }
        db.writableDatabase.update("tasks", cv, "id = ?", arrayOf(taskId))
    }

    override fun getTask(taskId: String): SavedTaskState? {
        db.readableDatabase.rawQuery("SELECT * FROM tasks WHERE id = ?", arrayOf(taskId)).use { c ->
            return if (c.moveToFirst()) readTask(c) else null
        }
    }

    override fun getLatestPausedTask(): SavedTaskState? {
        db.readableDatabase.rawQuery(
            "SELECT * FROM tasks WHERE status IN ('paused_waiting_model', 'paused') ORDER BY updated_at_ms DESC LIMIT 1",
            null
        ).use { c -> return if (c.moveToFirst()) readTask(c) else null }
    }

    fun listTasks(limit: Int = 20): List<SavedTaskState> {
        val out = mutableListOf<SavedTaskState>()
        db.readableDatabase.rawQuery("SELECT * FROM tasks ORDER BY updated_at_ms DESC LIMIT ?", arrayOf(limit.toString())).use { c ->
            while (c.moveToNext()) out.add(readTask(c))
        }
        return out
    }

    private fun readTask(c: android.database.Cursor) = SavedTaskState(
        id = c.getString(c.getColumnIndexOrThrow("id")),
        goal = c.getString(c.getColumnIndexOrThrow("goal")),
        lang = c.getString(c.getColumnIndexOrThrow("lang")),
        status = c.getString(c.getColumnIndexOrThrow("status")),
        step = c.getInt(c.getColumnIndexOrThrow("step")),
        maxSteps = c.getInt(c.getColumnIndexOrThrow("max_steps")),
        stateJson = c.getString(c.getColumnIndexOrThrow("state_json")),
        lastReply = c.getString(c.getColumnIndexOrThrow("last_reply")),
        error = c.getString(c.getColumnIndexOrThrow("error")),
        updatedAtMs = c.getLong(c.getColumnIndexOrThrow("updated_at_ms"))
    )

    fun formatTimestamp(ms: Long): String =
        Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
}
