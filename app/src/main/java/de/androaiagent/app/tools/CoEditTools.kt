package de.androaiagent.app.tools

import de.androaiagent.app.core.agent.ToolParam
import de.androaiagent.app.core.agent.ToolRegistry
import de.androaiagent.app.core.agent.ToolResult
import de.androaiagent.app.core.agent.ToolSpec
import de.androaiagent.app.core.documents.DocumentEditor
import de.androaiagent.app.core.security.ActionTier
import de.androaiagent.app.core.security.PermissionLevel
import de.androaiagent.app.data.AgentRepositories

/**
 * Collaborative document editing (category `coedit`): the agent edits Markdown
 * documents (stored as notes) together with the user — append, insert, replace,
 * outline, stats, history & restore. Every write first snapshots the previous
 * version into DocumentHistory, so any agent edit is reversible.
 * Reads are READ_ONLY; writes are LOCAL_DATA and require confirmation below
 * ApprovalTier 1. No security-core file is touched.
 */
object CoEditTools {
    fun registerAll(registry: ToolRegistry, repos: AgentRepositories) {

        fun applyEdit(ref: String, lang: String, transform: (String) -> String?): ToolResult {
            val existing = repos.notes.resolve(ref)
                ?: return ToolResult(false, if (lang == "en") "Document '$ref' not found." else "Dokument '$ref' nicht gefunden.")
            val updated = transform(existing.content)
                ?: return ToolResult(false, if (lang == "en") "Edit not applicable (target not found)." else "Bearbeitung nicht möglich (Ziel nicht gefunden).")
            repos.coEditHistory.snapshot(existing.slug, existing.content)
            val (ok, item, msg) = repos.notes.updateContent(existing.id, DocumentEditor.clamp(updated), lang)
            if (!ok || item == null) return ToolResult(false, msg)
            val st = DocumentEditor.stats(item.content)
            return ToolResult(true, "$msg\nWörter: ${st.words} · Zeichen: ${st.chars} · Zeilen: ${st.lines}")
        }

        registry.register(ToolSpec(
            name = "coedit_create", category = "coedit",
            permission = PermissionLevel.CONFIRM_REQUIRED, actionTier = ActionTier.LOCAL_DATA,
            descriptionDe = "Erstellt ein neues Dokument (Markdown) zum gemeinsamen Bearbeiten.",
            descriptionEn = "Creates a new Markdown document for co-editing.",
            params = listOf(
                ToolParam("title", "string", required = true, maxLength = 80),
                ToolParam("content", "string", defaultValue = "", maxLength = 8000),
                ToolParam("tags", "string", defaultValue = "", maxLength = 40)
            ),
            keywordsDe = listOf("dokument", "erstellen", "neu", "erarbeiten"),
            keywordsEn = listOf("document", "create", "new", "coedit"),
            handler = { args, lang ->
                val title = (args["title"] as? String).orEmpty()
                if (title.isBlank()) return@ToolSpec ToolResult(false, if (lang == "en") "Title required." else "Titel erforderlich.")
                val content = (args["content"] as? String).orEmpty().ifBlank { "# $title\n\n" }
                val (item, undoId) = repos.notes.create(title, content, (args["tags"] as? String).orEmpty())
                ToolResult(true, if (lang == "en") "Document '${item.title}' created (id ${item.id})." else "Dokument '${item.title}' erstellt (id ${item.id}).", undoId = undoId)
            }
        ))

        registry.register(ToolSpec(
            name = "coedit_open", category = "coedit",
            permission = PermissionLevel.READ_ONLY, actionTier = ActionTier.READ_ONLY,
            descriptionDe = "Liest ein Dokument komplett (für gemeinsame Bearbeitung).",
            descriptionEn = "Reads a complete document for co-editing.",
            params = listOf(ToolParam("ref", "string", required = true, maxLength = 80)),
            keywordsDe = listOf("dokument", "öffnen", "lesen", "anzeigen"),
            keywordsEn = listOf("document", "open", "read", "show"),
            handler = { args, lang ->
                val item = repos.notes.resolve((args["ref"] as? String).orEmpty())
                    ?: return@ToolSpec ToolResult(false, if (lang == "en") "Document not found." else "Dokument nicht gefunden.")
                ToolResult(true, "# ${item.title}\n\n${item.content}")
            }
        ))

        registry.register(ToolSpec(
            name = "coedit_append", category = "coedit",
            permission = PermissionLevel.CONFIRM_REQUIRED, actionTier = ActionTier.LOCAL_DATA,
            descriptionDe = "Hängt Text ans Ende eines Dokuments an.",
            descriptionEn = "Appends text to the end of a document.",
            params = listOf(
                ToolParam("ref", "string", required = true, maxLength = 80),
                ToolParam("text", "string", required = true, maxLength = 8000)
            ),
            keywordsDe = listOf("dokument", "anhängen", "ergänzen", "hinzufügen"),
            keywordsEn = listOf("document", "append", "add"),
            handler = { args, lang ->
                val text = (args["text"] as? String).orEmpty()
                if (text.isBlank()) return@ToolSpec ToolResult(false, if (lang == "en") "Text required." else "Text erforderlich.")
                applyEdit((args["ref"] as? String).orEmpty(), lang) { DocumentEditor.append(it, text) }
            }
        ))

        registry.register(ToolSpec(
            name = "coedit_insert", category = "coedit",
            permission = PermissionLevel.CONFIRM_REQUIRED, actionTier = ActionTier.LOCAL_DATA,
            descriptionDe = "Fügt Text an einer Zeichenposition oder unter einer Überschrift ein.",
            descriptionEn = "Inserts text at a character offset or below a heading.",
            params = listOf(
                ToolParam("ref", "string", required = true, maxLength = 80),
                ToolParam("text", "string", required = true, maxLength = 8000),
                ToolParam("offset", "integer", defaultValue = -1, minInt = -1, maxInt = 60_000),
                ToolParam("after_heading", "string", defaultValue = "", maxLength = 80)
            ),
            keywordsDe = listOf("dokument", "einfügen", "insert", "unter"),
            keywordsEn = listOf("document", "insert", "below"),
            handler = { args, lang ->
                val text = (args["text"] as? String).orEmpty()
                if (text.isBlank()) return@ToolSpec ToolResult(false, if (lang == "en") "Text required." else "Text erforderlich.")
                val heading = (args["after_heading"] as? String).orEmpty()
                val offset = (args["offset"] as? Int) ?: -1
                applyEdit((args["ref"] as? String).orEmpty(), lang) { current ->
                    if (heading.isNotBlank()) DocumentEditor.insertAfterHeading(current, heading, text)
                    else DocumentEditor.insertAt(current, if (offset >= 0) offset else current.length, text)
                }
            }
        ))

        registry.register(ToolSpec(
            name = "coedit_replace", category = "coedit",
            permission = PermissionLevel.CONFIRM_REQUIRED, actionTier = ActionTier.LOCAL_DATA,
            descriptionDe = "Ersetzt das erste Vorkommen eines Textes in einem Dokument.",
            descriptionEn = "Replaces the first occurrence of text in a document.",
            params = listOf(
                ToolParam("ref", "string", required = true, maxLength = 80),
                ToolParam("old_text", "string", required = true, maxLength = 2000),
                ToolParam("new_text", "string", required = true, maxLength = 4000)
            ),
            keywordsDe = listOf("dokument", "ersetzen", "korrigieren", "ändern"),
            keywordsEn = listOf("document", "replace", "correct", "change"),
            handler = { args, lang ->
                applyEdit((args["ref"] as? String).orEmpty(), lang) {
                    DocumentEditor.replaceFirst(it, (args["old_text"] as? String).orEmpty(), (args["new_text"] as? String).orEmpty())
                }
            }
        ))

        registry.register(ToolSpec(
            name = "coedit_delete_lines", category = "coedit",
            permission = PermissionLevel.CONFIRM_REQUIRED, actionTier = ActionTier.LOCAL_DATA,
            descriptionDe = "Löscht einen Zeilenbereich (1-basiert, inklusiv) aus einem Dokument.",
            descriptionEn = "Deletes an inclusive 1-based line range from a document.",
            params = listOf(
                ToolParam("ref", "string", required = true, maxLength = 80),
                ToolParam("from_line", "integer", required = true, minInt = 1, maxInt = 5000),
                ToolParam("to_line", "integer", required = true, minInt = 1, maxInt = 5000)
            ),
            keywordsDe = listOf("dokument", "löschen", "zeilen", "entfernen"),
            keywordsEn = listOf("document", "delete", "lines", "remove"),
            handler = { args, lang ->
                applyEdit((args["ref"] as? String).orEmpty(), lang) {
                    DocumentEditor.deleteLines(it, (args["from_line"] as? Int) ?: 1, (args["to_line"] as? Int) ?: 1)
                }
            }
        ))

        registry.register(ToolSpec(
            name = "coedit_outline", category = "coedit",
            permission = PermissionLevel.READ_ONLY, actionTier = ActionTier.READ_ONLY,
            descriptionDe = "Zeigt die Überschriften-Struktur eines Dokuments.",
            descriptionEn = "Shows the heading outline of a document.",
            params = listOf(ToolParam("ref", "string", required = true, maxLength = 80)),
            keywordsDe = listOf("dokument", "struktur", "überschriften", "gliederung"),
            keywordsEn = listOf("document", "outline", "headings", "structure"),
            handler = { args, lang ->
                val item = repos.notes.resolve((args["ref"] as? String).orEmpty())
                    ?: return@ToolSpec ToolResult(false, if (lang == "en") "Document not found." else "Dokument nicht gefunden.")
                val outline = DocumentEditor.outline(item.content)
                if (outline.isEmpty()) return@ToolSpec ToolResult(true, if (lang == "en") "No headings yet." else "Noch keine Überschriften.")
                ToolResult(true, outline.joinToString("\n") { "Z.${it.lineIndex + 1} ${"#".repeat(it.level)} ${it.title}" })
            }
        ))

        registry.register(ToolSpec(
            name = "coedit_stats", category = "coedit",
            permission = PermissionLevel.READ_ONLY, actionTier = ActionTier.READ_ONLY,
            descriptionDe = "Zeigt Statistiken (Wörter, Zeichen, Zeilen, Absätze) eines Dokuments.",
            descriptionEn = "Shows statistics (words, chars, lines, paragraphs) of a document.",
            params = listOf(ToolParam("ref", "string", required = true, maxLength = 80)),
            keywordsDe = listOf("dokument", "statistik", "wörter", "länge"),
            keywordsEn = listOf("document", "stats", "words", "length"),
            handler = { args, _ ->
                val item = repos.notes.resolve((args["ref"] as? String).orEmpty())
                    ?: return@ToolSpec ToolResult(false, "Dokument nicht gefunden.")
                val st = DocumentEditor.stats(item.content)
                ToolResult(true, "'${item.title}': ${st.words} Wörter · ${st.chars} Zeichen · ${st.lines} Zeilen · ${st.paragraphs} Absätze · ${st.headings} Überschriften")
            }
        ))

        registry.register(ToolSpec(
            name = "coedit_history", category = "coedit",
            permission = PermissionLevel.READ_ONLY, actionTier = ActionTier.READ_ONLY,
            descriptionDe = "Listet gespeicherte Versionen eines Dokuments.",
            descriptionEn = "Lists saved versions of a document.",
            params = listOf(ToolParam("ref", "string", required = true, maxLength = 80)),
            keywordsDe = listOf("dokument", "versionen", "historie", "verlauf"),
            keywordsEn = listOf("document", "versions", "history"),
            handler = { args, lang ->
                val item = repos.notes.resolve((args["ref"] as? String).orEmpty())
                    ?: return@ToolSpec ToolResult(false, if (lang == "en") "Document not found." else "Dokument nicht gefunden.")
                val versions = repos.coEditHistory.list(item.slug)
                if (versions.isEmpty()) return@ToolSpec ToolResult(true, if (lang == "en") "No saved versions yet." else "Noch keine gespeicherten Versionen.")
                ToolResult(true, versions.joinToString("\n") { "${it.id} · ${it.preview}" })
            }
        ))

        registry.register(ToolSpec(
            name = "coedit_restore", category = "coedit",
            permission = PermissionLevel.CONFIRM_REQUIRED, actionTier = ActionTier.LOCAL_DATA,
            descriptionDe = "Stellt eine gespeicherte Version eines Dokuments wieder her (aktuelle Version wird vorher gesichert).",
            descriptionEn = "Restores a saved version of a document (current version is snapshotted first).",
            params = listOf(
                ToolParam("ref", "string", required = true, maxLength = 80),
                ToolParam("version_id", "string", required = true, maxLength = 32)
            ),
            keywordsDe = listOf("dokument", "wiederherstellen", "version"),
            keywordsEn = listOf("document", "restore", "version"),
            handler = { args, lang ->
                val item = repos.notes.resolve((args["ref"] as? String).orEmpty())
                    ?: return@ToolSpec ToolResult(false, if (lang == "en") "Document not found." else "Dokument nicht gefunden.")
                val content = repos.coEditHistory.read(item.slug, (args["version_id"] as? String).orEmpty())
                    ?: return@ToolSpec ToolResult(false, if (lang == "en") "Version not found." else "Version nicht gefunden.")
                repos.coEditHistory.snapshot(item.slug, item.content)
                val (ok, _, msg) = repos.notes.updateContent(item.id, content, lang)
                ToolResult(ok, msg)
            }
        ))

        registry.register(ToolSpec(
            name = "coedit_diff", category = "coedit",
            permission = PermissionLevel.READ_ONLY, actionTier = ActionTier.READ_ONLY,
            descriptionDe = "Zeigt einen Zeilen-Diff zwischen der aktuellen Version und einer gespeicherten Version.",
            descriptionEn = "Shows a line diff between the current version and a saved version.",
            params = listOf(
                ToolParam("ref", "string", required = true, maxLength = 80),
                ToolParam("version_id", "string", required = true, maxLength = 32)
            ),
            keywordsDe = listOf("dokument", "diff", "unterschiede", "vergleich"),
            keywordsEn = listOf("document", "diff", "differences", "compare"),
            handler = { args, lang ->
                val item = repos.notes.resolve((args["ref"] as? String).orEmpty())
                    ?: return@ToolSpec ToolResult(false, if (lang == "en") "Document not found." else "Dokument nicht gefunden.")
                val old = repos.coEditHistory.read(item.slug, (args["version_id"] as? String).orEmpty())
                    ?: return@ToolSpec ToolResult(false, if (lang == "en") "Version not found." else "Version nicht gefunden.")
                ToolResult(true, DocumentEditor.formatDiff(DocumentEditor.diff(old, item.content)))
            }
        ))
    }
}
