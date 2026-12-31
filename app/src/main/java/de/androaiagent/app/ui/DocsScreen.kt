@file:OptIn(ExperimentalMaterial3Api::class)

package de.androaiagent.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.androaiagent.app.core.agent.ApprovalRequest
import de.androaiagent.app.core.config.EngineMode
import de.androaiagent.app.core.models.HuggingFaceHub
import de.androaiagent.app.core.security.HitlMode
import de.androaiagent.app.core.security.NetworkMode
import de.androaiagent.app.data.ChatMessageItem
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter


@Composable
fun DocsTab(
    state: UiState,
    vm: MainViewModel,
    onPickDocument: () -> Unit,
    onPickSafFolder: () -> Unit = {},
    onRequestMediaPerm: () -> Unit = {}
) {
    var query by remember { mutableStateOf("") }
    var showAddSheet by remember { mutableStateOf(false) }
    var subTab by remember { mutableIntStateOf(0) } // 0=Dokumente & Notizen, 1=Galerie-Katalog, 2=Co-Edit

    if (subTab == 2) {
        CoEditTab(state = state, vm = vm)
        return
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
            contentPadding = PaddingValues(top = 12.dp, bottom = 92.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = subTab == 0,
                        onClick = { subTab = 0 },
                        label = { Text("Dokumente & Notizen", fontSize = 12.sp) },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = subTab == 1,
                        onClick = { subTab = 1 },
                        label = { Text("Galerie-Katalog (${state.mediaCatalogStats.totalCount})", fontSize = 12.sp) },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = subTab == 2,
                        onClick = { subTab = 2 },
                        label = { Text("Gemeinsam bearbeiten", fontSize = 12.sp) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            if (subTab == 1) {
                item {
                    val st = state.mediaCatalogStats
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = AmoledColors.Surface),
                        border = BorderStroke(1.dp, AmoledColors.Cyan.copy(alpha = 0.45f))
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Fotos & Videos Katalog", style = MaterialTheme.typography.titleMedium)
                                StatusBadge(
                                    if (state.settings.allowMediaDelete) "Lösch-Anfragen AN" else "5-fach gesperrt",
                                    if (state.settings.allowMediaDelete) AmoledColors.Amber else AmoledColors.Emerald
                                )
                            }
                            Text(
                                "EXIF, GPS-Ort, Gesichter, Schärfe, dHash-Duplikate & optionales Cloud-Vision-Tagging. Keine automatische Löschung!",
                                style = MaterialTheme.typography.bodySmall,
                                color = AmoledColors.TextSecondary
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                                StatusBadge("${st.imageCount} Fotos", AmoledColors.Cyan)
                                StatusBadge("${st.videoCount} Videos", AmoledColors.Indigo)
                                StatusBadge("${st.albumCount} Alben", AmoledColors.Violet)
                                StatusBadge("${st.visionCount} Vision", AmoledColors.Emerald)
                            }
                            if (!state.hasMediaGalleryPerm) {
                                Button(
                                    onClick = onRequestMediaPerm,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Galerie-Berechtigung erteilen")
                                }
                            } else {
                                Button(
                                    onClick = { vm.scanMediaGallery() },
                                    enabled = !state.isScanningMedia,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    if (state.isScanningMedia) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                            color = Color(0xFF031525)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text("Scanne Metadaten…")
                                    } else {
                                        Icon(Icons.Default.DocumentScanner, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Galerie scannen")
                                    }
                                }
                            }
                        }
                    }
                }

                if (state.recentMediaItems.isEmpty()) {
                    item { EmptyCard("Noch keine Medien katalogisiert — tippe oben auf 'Galerie scannen'.") }
                } else {
                    items(state.recentMediaItems, key = { it.mediaId }) { m ->
                        Card(
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = AmoledColors.Surface),
                            border = BorderStroke(1.dp, AmoledColors.Border)
                        ) {
                            Column(modifier = Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        m.displayName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    StatusBadge(
                                        m.category.ifBlank { m.mediaType.uppercase() },
                                        if (m.mediaType == "video") AmoledColors.Indigo else AmoledColors.Cyan
                                    )
                                }
                                val metaParts = buildList {
                                    if (m.customAlbum.isNotBlank()) add("Album: ${m.customAlbum}")
                                    if (m.locationLabel.isNotBlank()) add("📍 ${m.locationLabel}")
                                    if (m.cameraModel.isNotBlank()) add("📷 ${m.cameraModel}")
                                    if (m.faceCount > 0) add("👤 ${m.faceCount}")
                                    if (m.mediaType == "image" && m.sharpness > 0.0) add("Schärfe ${m.sharpness.toInt()}")
                                    if (m.mediaType == "video" && m.durationMs > 0L) add("${m.durationMs / 1000L}s")
                                }
                                if (metaParts.isNotEmpty()) {
                                    Text(metaParts.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = AmoledColors.TextSecondary)
                                }
                                if (m.aiSummary.isNotBlank()) {
                                    Text("AI: ${m.aiSummary}", style = MaterialTheme.typography.bodySmall, color = AmoledColors.Emerald, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            } else {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it; vm.searchDocsAndNotes(it) },
                            placeholder = { Text("Suche (${state.ftsMode.uppercase()})…") },
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                            shape = RoundedCornerShape(18.dp),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        FilledTonalIconButton(onClick = onPickSafFolder) {
                            Icon(
                                Icons.Default.FolderOpen,
                                contentDescription = "SAF-Ordner verbinden",
                                tint = if (state.settings.safFolderUri.isNotBlank()) AmoledColors.Emerald else AmoledColors.TextMuted
                            )
                        }
                        FilledTonalIconButton(onClick = onPickDocument) {
                            Icon(Icons.Default.UploadFile, contentDescription = "PDF/Dokument importieren", tint = AmoledColors.Cyan)
                        }
                    }
                }

                item { Text("Dokumente (${state.documents.size})", style = MaterialTheme.typography.titleMedium) }
                if (state.documents.isEmpty()) {
                    item { EmptyCard("Tippe oben rechts auf das Upload-Icon, um PDF, Markdown, TXT, CSV oder ICS zu importieren.") }
                } else {
                    items(state.documents, key = { it.id }) { doc ->
                        Card(
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = AmoledColors.Surface),
                            border = BorderStroke(1.dp, AmoledColors.Border)
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(doc.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                    StatusBadge(doc.ext.uppercase().ifBlank { "DOC" }, AmoledColors.Cyan)
                                }
                                Text(doc.content.take(180), style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }

                item { Text("Notizen (${state.notes.size})", style = MaterialTheme.typography.titleMedium) }
                if (state.notes.isEmpty()) {
                    item { EmptyCard("Noch keine Notizen vorhanden.") }
                } else {
                    items(state.notes, key = { it.id }) { n ->
                        Card(
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = AmoledColors.Surface),
                            border = BorderStroke(1.dp, AmoledColors.Border)
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(n.title, style = MaterialTheme.typography.titleMedium)
                                if (n.tags.isNotBlank()) Text("#${n.tags}", style = MaterialTheme.typography.bodySmall, color = AmoledColors.Cyan)
                                Text(n.content.take(200), style = MaterialTheme.typography.bodySmall, color = AmoledColors.TextSecondary)
                            }
                        }
                    }
                }

                if (state.habits.isNotEmpty()) {
                    item { Text("Habits (${state.habits.size})", style = MaterialTheme.typography.titleMedium) }
                    items(state.habits, key = { it.id }) { h ->
                        Card(
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = AmoledColors.Surface),
                            border = BorderStroke(1.dp, AmoledColors.Border)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(h.name, style = MaterialTheme.typography.titleMedium)
                                    Text("Streak: ${h.streak} Tage", style = MaterialTheme.typography.bodySmall, color = AmoledColors.Emerald)
                                }
                                FilledTonalButton(onClick = { vm.checkInHabit(h) }, shape = RoundedCornerShape(12.dp)) {
                                    Text("Check-In")
                                }
                            }
                        }
                    }
                }

                if (state.memories.isNotEmpty()) {
                    item { Text("Langzeit-Wissen (${state.memories.size})", style = MaterialTheme.typography.titleMedium) }
                    items(state.memories, key = { it.key }) { mem ->
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = AmoledColors.Surface),
                            border = BorderStroke(1.dp, AmoledColors.Border)
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(mem.key, style = MaterialTheme.typography.labelMedium, color = AmoledColors.Cyan)
                                Text(mem.value, style = MaterialTheme.typography.bodySmall, color = AmoledColors.TextSecondary)
                            }
                        }
                    }
                }
            }
        }

        if (subTab == 0) {
            FloatingActionButton(
                onClick = { showAddSheet = true },
                containerColor = AmoledColors.Cyan,
                contentColor = Color(0xFF031525),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.align(Alignment.BottomEnd).padding(18.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = "Notiz/Habit/Wissen")
            }
        }
    }

    if (showAddSheet) {
        DocsCreatorSheet(
            onDismiss = { showAddSheet = false },
            onAddNote = { t, c, tags -> vm.addNote(t, c, tags); showAddSheet = false },
            onAddHabit = { name -> vm.addHabit(name); showAddSheet = false },
            onAddMemory = { k, v -> vm.addMemory(k, v); showAddSheet = false },
            onPickDoc = { showAddSheet = false; onPickDocument() }
        )
    }
}

@Composable
private fun DocsCreatorSheet(
    onDismiss: () -> Unit,
    onAddNote: (String, String, String) -> Unit,
    onAddHabit: (String) -> Unit,
    onAddMemory: (String, String) -> Unit,
    onPickDoc: () -> Unit
) {
    var mode by remember { mutableIntStateOf(0) }
    var f1 by remember { mutableStateOf("") }
    var f2 by remember { mutableStateOf("") }
    var f3 by remember { mutableStateOf("") }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = AmoledColors.Surface) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Wissen hinzufügen", style = MaterialTheme.typography.titleLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("Notiz", "Habit", "Fakt", "PDF").forEachIndexed { idx, lbl ->
                    FilterChip(
                        selected = mode == idx,
                        onClick = { if (idx == 3) onPickDoc() else { mode = idx; f1 = ""; f2 = ""; f3 = "" } },
                        label = { Text(lbl) }
                    )
                }
            }
            when (mode) {
                0 -> {
                    OutlinedTextField(value = f1, onValueChange = { f1 = it }, label = { Text("Titel") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = f2, onValueChange = { f2 = it }, label = { Text("Inhalt (Markdown)") }, modifier = Modifier.fillMaxWidth().heightIn(min = 90.dp))
                    OutlinedTextField(value = f3, onValueChange = { f3 = it }, label = { Text("Tags (optional)") }, modifier = Modifier.fillMaxWidth())
                    Button(onClick = { onAddNote(f1, f2, f3) }, enabled = f1.isNotBlank() && f2.isNotBlank(), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                        Text("Notiz speichern")
                    }
                }
                1 -> {
                    OutlinedTextField(value = f1, onValueChange = { f1 = it }, label = { Text("Habit-Name (z.B. 30 Min Sport)") }, modifier = Modifier.fillMaxWidth())
                    Button(onClick = { onAddHabit(f1) }, enabled = f1.isNotBlank(), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                        Text("Habit erstellen")
                    }
                }
                2 -> {
                    OutlinedTextField(value = f1, onValueChange = { f1 = it }, label = { Text("Schlüssel (z.B. arbeit_start)") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = f2, onValueChange = { f2 = it }, label = { Text("Wert") }, modifier = Modifier.fillMaxWidth())
                    Button(onClick = { onAddMemory(f1, f2) }, enabled = f1.isNotBlank() && f2.isNotBlank(), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                        Text("Im Langzeit-Gedächtnis speichern")
                    }
                }
            }
        }
    }
}

// ── TAB 4: SYSTEM (CRON, HYPEROS, SECURITY, BACKUP, AUDIT, EXTERNAL API) ─────

