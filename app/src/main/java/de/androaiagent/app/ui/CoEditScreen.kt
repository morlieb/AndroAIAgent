@file:OptIn(ExperimentalMaterial3Api::class)

package de.androaiagent.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.androaiagent.app.core.documents.DocumentEditor
import de.androaiagent.app.data.NoteItem
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Co-editing workspace: pick a Markdown document, edit it with a Material 3
 * formatting toolbar, see live statistics & outline, restore version history —
 * and keep the agent in the loop via the "Ask agent" bar. Agent edits happen
 * through the `coedit_*` tools and are snapshot-protected.
 */
@Composable
fun CoEditTab(state: UiState, vm: MainViewModel) {
    var selected by remember { mutableStateOf<NoteItem?>(null) }
    var draft by remember { mutableStateOf("") }
    var showHistory by remember { mutableStateOf(false) }
    var askPrompt by remember { mutableStateOf("") }

    val current = selected ?: state.notes.firstOrNull()
    LaunchedEffect(current?.id) {
        if (current != null && draft.isEmpty()) draft = current.content
        current?.let { vm.loadCoEditHistory(it.slug) }
    }
    LaunchedEffect(state.notes) {
        val sel = selected
        if (sel != null) {
            state.notes.firstOrNull { it.id == sel.id }?.let { fresh ->
                if (fresh.content != sel.content && draft.isBlank()) draft = fresh.content
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp).padding(top = 12.dp, bottom = 84.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Gemeinsam bearbeiten", style = MaterialTheme.typography.titleLarge)
        Text(
            "Dokumente mit dem Agenten erarbeiten: du tippst, der Agent schlägt Änderungen über die coedit-Tools vor — jede Änderung wird vorher als Version gesichert.",
            style = MaterialTheme.typography.bodySmall,
            color = AmoledColors.TextSecondary
        )

        if (state.notes.isEmpty()) {
            EmptyCard("Noch keine Dokumente. Erstelle unten eines oder im Chat: „Erstelle ein Dokument …“")
            Button(
                onClick = { vm.addNote("Neues Dokument", "# Neues Dokument\n\n", "") },
                shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()
            ) { Text("Neues Dokument erstellen") }
            return@Column
        }

        // Document picker
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(state.notes, key = { it.id }) { n ->
                FilterChip(
                    selected = current?.id == n.id,
                    onClick = { selected = n; draft = n.content; vm.loadCoEditHistory(n.slug) },
                    label = { Text(n.title, fontSize = 12.sp) }
                )
            }
        }

        val note = current!!
        val stats = remember(draft) { DocumentEditor.stats(draft) }
        val outline = remember(draft) { DocumentEditor.outline(draft) }

        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = AmoledColors.Surface),
            border = BorderStroke(1.dp, AmoledColors.Cyan.copy(alpha = 0.4f))
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusBadge("${stats.words} Wörter", AmoledColors.Cyan)
                    StatusBadge("${stats.lines} Zeilen", AmoledColors.Indigo)
                    StatusBadge("${stats.headings} Überschriften", AmoledColors.Emerald)
                    StatusBadge("${stats.chars} Zeichen", AmoledColors.Violet)
                }
                if (outline.isNotEmpty()) {
                    Text("Gliederung", style = MaterialTheme.typography.labelLarge, color = AmoledColors.TextSecondary)
                    outline.take(6).forEach { h ->
                        Text("${"#".repeat(h.level)} ${h.title}", style = MaterialTheme.typography.bodySmall, color = AmoledColors.TextSecondary)
                    }
                }
            }
        }

        // Formatting toolbar (acts on the last line / selection-free, line-based)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(
                "H1" to "h1", "H2" to "h2", "H3" to "h3",
                "B" to "bold", "I" to "italic", "•" to "bullet", ">" to "quote", "</>" to "code"
            ).forEach { (label, style) ->
                FilterChip(
                    selected = false,
                    onClick = {
                        val lastLine = draft.lines().lastIndex.coerceAtLeast(0) + 1
                        draft = DocumentEditor.formatLine(draft, lastLine, style)
                    },
                    label = { Text(label, fontSize = 12.sp) }
                )
            }
        }

        // Editor
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = AmoledColors.Surface),
            border = BorderStroke(1.dp, AmoledColors.Border)
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(note.title, style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 220.dp, max = 420.dp),
                    shape = RoundedCornerShape(16.dp),
                    placeholder = { Text("Markdown schreiben …") }
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { vm.saveCoEditContent(note, draft) },
                        enabled = draft != note.content,
                        shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f)
                    ) { Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text("Speichern (Version sichern)") }
                    FilledTonalButton(
                        onClick = { showHistory = !showHistory },
                        shape = RoundedCornerShape(14.dp)
                    ) { Icon(Icons.Default.History, contentDescription = null, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text("Verlauf") }
                }
            }
        }

        if (showHistory) {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = AmoledColors.Surface),
                border = BorderStroke(1.dp, AmoledColors.Amber.copy(alpha = 0.4f))
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Versionen", style = MaterialTheme.typography.titleSmall)
                    if (state.coEditVersionsForSlug != note.slug || state.coEditVersions.isEmpty()) {
                        Text("Keine gespeicherten Versionen — jede Speicherung/Änderung sichert zuerst die bisherige Fassung.", style = MaterialTheme.typography.bodySmall, color = AmoledColors.TextSecondary)
                    } else {
                        state.coEditVersions.take(10).forEach { v ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(v.id, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                    Text(v.preview.ifBlank { "(leer)" }, style = MaterialTheme.typography.bodySmall, color = AmoledColors.TextSecondary, maxLines = 1)
                                }
                                TextButton(onClick = { vm.restoreCoEditVersion(note, v.id) }) { Text("Wiederherstellen") }
                            }
                        }
                    }
                }
            }
        }

        // Ask agent
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = AmoledColors.Surface),
            border = BorderStroke(1.dp, AmoledColors.Border)
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Agent fragen", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = askPrompt, onValueChange = { askPrompt = it },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp), singleLine = true,
                        placeholder = { Text("z. B. Fasse das Dokument in 3 Sätzen zusammen") }
                    )
                    FilledTonalIconButton(onClick = { vm.askAgentAboutDoc(note, askPrompt); askPrompt = "" }) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "An Agent senden")
                    }
                }
                Text(
                    "Der Agent kann mit coedit_append / coedit_insert / coedit_replace bearbeiten — du bestätigst jede Änderung.",
                    style = MaterialTheme.typography.bodySmall, color = AmoledColors.TextSecondary
                )
            }
        }
    }
}

private fun formatVersionTime(ms: Long): String =
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))
