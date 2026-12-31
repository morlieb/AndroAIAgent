package de.androaiagent.app.data

import de.androaiagent.app.core.security.FileSandbox
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class DocumentVersion(val id: String, val slug: String, val createdAtMs: Long, val preview: String)

/**
 * File-based version history for co-edited Markdown documents.
 * Snapshots live under `<workspace>/notes_history/<slug>/<timestamp>.md` and are
 * only ever accessed through FileSandbox, so history cannot escape the workspace.
 */
class DocumentHistory(private val workspaceRoot: File) {

    private val historyRoot = File(workspaceRoot, "notes_history").apply { mkdirs() }

    fun snapshot(slug: String, content: String): DocumentVersion {
        val ts = System.currentTimeMillis()
        val id = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").format(
            Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault())
        )
        val dir = FileSandbox.resolveSafe(workspaceRoot, "notes_history/${FileSandbox.sanitizeSlug(slug)}")
        dir.mkdirs()
        val file = File(dir, "$id.md")
        file.writeText(content, Charsets.UTF_8)
        return DocumentVersion(id, FileSandbox.sanitizeSlug(slug), ts, content.lines().firstOrNull().orEmpty().take(80))
    }

    fun list(slug: String, limit: Int = 20): List<DocumentVersion> {
        val dir = FileSandbox.resolveSafe(workspaceRoot, "notes_history/${FileSandbox.sanitizeSlug(slug)}")
        if (!dir.isDirectory) return emptyList()
        return dir.listFiles { f -> f.isFile && f.extension == "md" }
            ?.sortedByDescending { it.lastModified() }
            ?.take(limit)
            ?.map { f ->
                DocumentVersion(
                    id = f.nameWithoutExtension,
                    slug = FileSandbox.sanitizeSlug(slug),
                    createdAtMs = f.lastModified(),
                    preview = runCatching { f.readText(Charsets.UTF_8).lines().firstOrNull().orEmpty() }.getOrDefault("").take(80)
                )
            }
            .orEmpty()
    }

    fun read(slug: String, versionId: String): String? {
        val safeId = versionId.filter { it.isLetterOrDigit() || it == '-' || it == '_' }
        if (safeId != versionId) return null
        val file = FileSandbox.resolveSafe(
            workspaceRoot,
            "notes_history/${FileSandbox.sanitizeSlug(slug)}/$safeId.md"
        )
        return if (file.isFile) runCatching { file.readText(Charsets.UTF_8) }.getOrNull() else null
    }
}
