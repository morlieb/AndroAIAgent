package de.androaiagent.app.android

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import java.io.BufferedReader
import java.io.InputStreamReader

data class SafFileEntry(
    val documentId: String,
    val name: String,
    val mimeType: String,
    val sizeBytes: Long,
    val isDir: Boolean
)

/**
 * Hardened Storage Access Framework (ACTION_OPEN_DOCUMENT_TREE) bridge.
 * Zero broad storage permission required; enforces extension allowlist & filename traversal guards.
 */
object SafFolderBridge {
    private val ALLOWED_READ_EXT = setOf("txt", "md", "markdown", "csv", "json", "ics", "log")
    private val ALLOWED_WRITE_EXT = setOf("md", "txt")
    private const val MAX_READ_CHARS = 12_000

    fun isSafeFileName(name: String): Boolean {
        val cleaned = name.trim()
        if (cleaned.isEmpty() || cleaned.length > 100) return false
        if (cleaned.contains("..") || cleaned.contains('/') || cleaned.contains('\\') || cleaned.contains('\u0000')) {
            return false
        }
        return true
    }

    fun isAllowedWriteExt(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext in ALLOWED_WRITE_EXT
    }

    fun isAllowedReadExt(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext in ALLOWED_READ_EXT
    }

    fun persistTreePermission(context: Context, treeUri: Uri) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching {
            context.contentResolver.takePersistableUriPermission(treeUri, flags)
        }
    }

    fun listFiles(context: Context, treeUriStr: String, filterQuery: String = "", limit: Int = 25): List<SafFileEntry> {
        if (treeUriStr.isBlank()) return emptyList()
        val treeUri = Uri.parse(treeUriStr)
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, rootDocId)
        val proj = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE
        )
        val q = filterQuery.trim().lowercase()
        val results = mutableListOf<SafFileEntry>()
        context.contentResolver.query(childrenUri, proj, null, null, null)?.use { c ->
            while (c.moveToNext() && results.size < limit.coerceIn(1, 50)) {
                val id = c.getString(0) ?: continue
                val name = c.getString(1) ?: continue
                val mime = c.getString(2) ?: ""
                val size = if (c.isNull(3)) 0L else c.getLong(3)
                val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                if (q.isNotEmpty() && !name.lowercase().contains(q)) continue
                results.add(SafFileEntry(id, name, mime, size, isDir))
            }
        }
        return results.sortedWith(compareBy<SafFileEntry> { !it.isDir }.thenBy { it.name.lowercase() })
    }

    fun readTextFile(context: Context, treeUriStr: String, fileName: String): Pair<Boolean, String> {
        if (treeUriStr.isBlank()) return false to "Kein SAF-Ordner verbunden (Tab Docs → Ordner verbinden)."
        if (!isSafeFileName(fileName) || !isAllowedReadExt(fileName)) {
            return false to "Dateiname oder Endung nicht erlaubt (nur ${ALLOWED_READ_EXT.joinToString(", ")})."
        }
        val match = listFiles(context, treeUriStr, fileName, limit = 50)
            .firstOrNull { !it.isDir && it.name.equals(fileName.trim(), ignoreCase = true) }
            ?: return false to "Datei '$fileName' nicht im verbundenen SAF-Ordner gefunden."
        val docUri = DocumentsContract.buildDocumentUriUsingTree(Uri.parse(treeUriStr), match.documentId)
        return try {
            val content = context.contentResolver.openInputStream(docUri)?.use { ins ->
                BufferedReader(InputStreamReader(ins, Charsets.UTF_8)).use { r ->
                    val sb = StringBuilder()
                    val buf = CharArray(2048)
                    while (sb.length < MAX_READ_CHARS) {
                        val n = r.read(buf, 0, minOf(buf.size, MAX_READ_CHARS - sb.length))
                        if (n <= 0) break
                        sb.append(buf, 0, n)
                    }
                    sb.toString()
                }
            }.orEmpty()
            true to content
        } catch (e: Exception) {
            false to "Lesefehler: ${e.message}"
        }
    }

    fun writeNoteFile(context: Context, treeUriStr: String, fileName: String, content: String): Pair<Boolean, String> {
        if (treeUriStr.isBlank()) return false to "Kein SAF-Ordner verbunden."
        val safeName = if (fileName.contains('.')) fileName.trim() else "${fileName.trim()}.md"
        if (!isSafeFileName(safeName) || !isAllowedWriteExt(safeName)) {
            return false to "Nur .md oder .txt Dateinamen ohne Pfadzeichen erlaubt."
        }
        return try {
            val treeUri = Uri.parse(treeUriStr)
            val existing = listFiles(context, treeUriStr, safeName, limit = 50)
                .firstOrNull { !it.isDir && it.name.equals(safeName, ignoreCase = true) }
            val docUri = if (existing != null) {
                DocumentsContract.buildDocumentUriUsingTree(treeUri, existing.documentId)
            } else {
                val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, DocumentsContract.getTreeDocumentId(treeUri))
                val mime = if (safeName.endsWith(".md", true)) "text/markdown" else "text/plain"
                DocumentsContract.createDocument(context.contentResolver, parentUri, mime, safeName)
                    ?: return false to "SAF-Datei konnte nicht erstellt werden."
            }
            context.contentResolver.openOutputStream(docUri, "wt")?.use { out ->
                out.write(content.take(20_000).toByteArray(Charsets.UTF_8))
            } ?: return false to "Kein Schreibzugriff auf SAF-Ordner."
            true to "Gespeichert: $safeName (${content.length} Zeichen)"
        } catch (e: Exception) {
            false to "Schreibfehler: ${e.message}"
        }
    }
}
