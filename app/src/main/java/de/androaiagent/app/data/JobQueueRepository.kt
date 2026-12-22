package de.androaiagent.app.data

import android.content.ContentValues
import android.database.Cursor
import java.util.UUID

data class QueuedJobItem(
    val id: String,
    val title: String,
    val prompt: String,
    val priority: String = "normal", // "high" | "normal" | "low"
    val requiresCharging: Boolean = true,
    val maxSteps: Int = 25,
    val currentStep: Int = 0,
    val status: String = "queued", // "queued" | "running" | "paused_charging" | "waiting_approval" | "paused" | "completed" | "failed"
    val taskId: String = "",
    val resultText: String = "",
    val lastError: String = "",
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis(),
    val finishedAtMs: Long? = null
) {
    val isPending: Boolean get() = status in setOf("queued", "paused_charging", "paused")
    val isTerminal: Boolean get() = status in setOf("completed", "failed")
}

/**
 * Pure JVM helper for deterministic queue selection and charging gates (unit-testable).
 */
object JobQueuePolicy {
    fun priorityRank(priority: String): Int = when (priority.lowercase()) {
        "high" -> 0
        "normal" -> 1
        "low" -> 2
        else -> 1
    }

    fun canRunNow(job: QueuedJobItem, isCharging: Boolean, forceOverride: Boolean = false): Boolean {
        if (job.status == "completed" || job.status == "running") return false
        if (job.requiresCharging && !isCharging && !forceOverride) return false
        return true
    }

    fun pickNextRunnable(jobs: List<QueuedJobItem>, isCharging: Boolean): QueuedJobItem? =
        jobs
            .filter { it.isPending && canRunNow(it, isCharging) }
            .sortedWith(compareBy<QueuedJobItem> { priorityRank(it.priority) }.thenBy { it.createdAtMs })
            .firstOrNull()

    fun clampSteps(steps: Int): Int = steps.coerceIn(5, 50)
}

class JobQueueRepository(private val db: AgentDatabase) {
    fun enqueue(
        prompt: String,
        title: String = "",
        requiresCharging: Boolean = true,
        maxSteps: Int = 25,
        priority: String = "normal"
    ): QueuedJobItem {
        val now = System.currentTimeMillis()
        val id = "job_" + UUID.randomUUID().toString().take(8)
        val cleanPrompt = prompt.trim().take(2000)
        val cleanTitle = title.trim().ifBlank { cleanPrompt.take(48) }
        val cleanPrio = if (priority in setOf("high", "normal", "low")) priority else "normal"
        val cleanSteps = JobQueuePolicy.clampSteps(maxSteps)
        val cv = ContentValues().apply {
            put("id", id)
            put("title", cleanTitle)
            put("prompt", cleanPrompt)
            put("priority", cleanPrio)
            put("requires_charging", if (requiresCharging) 1 else 0)
            put("max_steps", cleanSteps)
            put("current_step", 0)
            put("status", "queued")
            put("task_id", "")
            put("result_text", "")
            put("last_error", "")
            put("created_at_ms", now)
            put("updated_at_ms", now)
            putNull("finished_at_ms")
        }
        db.writableDatabase.insertOrThrow("job_queue", null, cv)
        return get(id)!!
    }

    fun get(id: String): QueuedJobItem? {
        db.readableDatabase.rawQuery("SELECT * FROM job_queue WHERE id = ?", arrayOf(id)).use { c ->
            return if (c.moveToFirst()) read(c) else null
        }
    }

    fun listAll(limit: Int = 50): List<QueuedJobItem> {
        val out = mutableListOf<QueuedJobItem>()
        db.readableDatabase.rawQuery(
            "SELECT * FROM job_queue ORDER BY CASE WHEN status IN ('running','queued','paused_charging','waiting_approval','paused') THEN 0 ELSE 1 END, updated_at_ms DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) out.add(read(c))
        }
        return out
    }

    fun listPending(): List<QueuedJobItem> = listAll(50).filter { it.isPending }

    fun updateStatus(
        id: String,
        status: String,
        currentStep: Int? = null,
        taskId: String? = null,
        resultText: String? = null,
        error: String? = null,
        finished: Boolean = false
    ) {
        val cv = ContentValues().apply {
            put("status", status)
            put("updated_at_ms", System.currentTimeMillis())
            if (currentStep != null) put("current_step", currentStep)
            if (taskId != null) put("task_id", taskId)
            if (resultText != null) put("result_text", resultText.take(4000))
            if (error != null) put("last_error", error.take(400))
            if (finished) put("finished_at_ms", System.currentTimeMillis())
        }
        db.writableDatabase.update("job_queue", cv, "id = ?", arrayOf(id))
    }

    fun resetForRetry(id: String) {
        updateStatus(id, status = "queued", error = "", finished = false)
    }

    fun delete(id: String) {
        db.writableDatabase.delete("job_queue", "id = ?", arrayOf(id))
    }

    fun clearFinished() {
        db.writableDatabase.delete("job_queue", "status IN ('completed','failed')", null)
    }

    private fun read(c: Cursor) = QueuedJobItem(
        id = c.getString(c.getColumnIndexOrThrow("id")),
        title = c.getString(c.getColumnIndexOrThrow("title")),
        prompt = c.getString(c.getColumnIndexOrThrow("prompt")),
        priority = c.getString(c.getColumnIndexOrThrow("priority")),
        requiresCharging = c.getInt(c.getColumnIndexOrThrow("requires_charging")) != 0,
        maxSteps = c.getInt(c.getColumnIndexOrThrow("max_steps")),
        currentStep = c.getInt(c.getColumnIndexOrThrow("current_step")),
        status = c.getString(c.getColumnIndexOrThrow("status")),
        taskId = c.getString(c.getColumnIndexOrThrow("task_id")),
        resultText = c.getString(c.getColumnIndexOrThrow("result_text")),
        lastError = c.getString(c.getColumnIndexOrThrow("last_error")),
        createdAtMs = c.getLong(c.getColumnIndexOrThrow("created_at_ms")),
        updatedAtMs = c.getLong(c.getColumnIndexOrThrow("updated_at_ms")),
        finishedAtMs = if (c.isNull(c.getColumnIndexOrThrow("finished_at_ms"))) null else c.getLong(c.getColumnIndexOrThrow("finished_at_ms"))
    )
}
