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
fun PlanTab(
    state: UiState,
    vm: MainViewModel,
    onShareIcs: () -> Unit
) {
    var filter by remember { mutableIntStateOf(0) } // 0=Alle, 1=Todos, 2=Termine, 3=Timer
    var showAddSheet by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
            contentPadding = PaddingValues(top = 12.dp, bottom = 92.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("Alle", "Todos (${state.todos.count { it.status == "open" }})", "Termine (${state.events.size})", "Timer (${state.timers.size})").forEachIndexed { idx, label ->
                        FilterChip(selected = filter == idx, onClick = { filter = idx }, label = { Text(label, fontSize = 12.sp) })
                    }
                }
            }

            // Reconcile & Auto-Plan Hero Card
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = AmoledColors.Surface),
                    border = BorderStroke(1.dp, AmoledColors.Border)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Abgleich & Tagesplan", style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { vm.runReconcile() }, shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f)) {
                                Text("Abgleich", fontSize = 12.sp)
                            }
                            FilledTonalButton(onClick = { vm.runAutoPlanDay() }, shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f)) {
                                Text("Auto-Plan", fontSize = 12.sp)
                            }
                            OutlinedButton(onClick = onShareIcs, shape = RoundedCornerShape(14.dp)) {
                                Text(".ics", fontSize = 12.sp)
                            }
                        }
                        if (state.reconcileSummary.isNotBlank()) {
                            Text(state.reconcileSummary, style = MaterialTheme.typography.bodySmall, color = AmoledColors.TextSecondary)
                        }
                        if (state.autoPlanSummary.isNotBlank()) {
                            Text(state.autoPlanSummary, style = MaterialTheme.typography.bodySmall, color = AmoledColors.Emerald)
                        }
                    }
                }
            }

            // Google Calendar & Connected Accounts
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = AmoledColors.Surface),
                    border = BorderStroke(1.dp, AmoledColors.Indigo.copy(alpha = 0.4f))
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Google Kalender & Konten", style = MaterialTheme.typography.titleMedium)
                            TextButton(
                                onClick = { vm.openGoogleService("calendar") },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Öffnen", fontSize = 11.5.sp)
                            }
                        }
                        if (state.availableCalendars.isEmpty()) {
                            Text(
                                "Keine synchronisierten Android-Kalender gefunden oder Berechtigung fehlt.",
                                style = MaterialTheme.typography.bodySmall,
                                color = AmoledColors.TextMuted
                            )
                        } else {
                            Text(
                                "Standard-Schreibkalender:",
                                style = MaterialTheme.typography.labelSmall,
                                color = AmoledColors.TextSecondary
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                FilterChip(
                                    selected = state.settings.defaultCalendarId <= 0L,
                                    onClick = { vm.setDefaultCalendarId(-1L) },
                                    label = { Text("Auto (Google zuerst)", fontSize = 11.sp) }
                                )
                                state.availableCalendars.filter { it.writable }.forEach { cal ->
                                    val label = "${cal.displayName.take(18)} (${cal.providerLabel})"
                                    FilterChip(
                                        selected = state.settings.defaultCalendarId == cal.id,
                                        onClick = { vm.setDefaultCalendarId(cal.id) },
                                        label = { Text(label, fontSize = 11.sp) }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Active Timers
            if ((filter == 0 || filter == 3) && state.timers.isNotEmpty()) {
                item { Text("Aktive Timer", style = MaterialTheme.typography.titleMedium) }
                items(state.timers, key = { it.id }) { t ->
                    val rem = ((t.expiresAtMs - state.nowMs) / 1000L).coerceAtLeast(0L)
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = AmoledColors.Surface),
                        border = BorderStroke(1.dp, AmoledColors.Amber.copy(alpha = 0.5f))
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(t.label, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Verbleibend: ${rem / 60}m ${String.format("%02d", rem % 60)}s",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = AmoledColors.Amber
                                )
                            }
                            IconButton(onClick = { vm.cancelTimer(t.id) }) {
                                Icon(Icons.Default.Cancel, contentDescription = "Stopp", tint = AmoledColors.Crimson)
                            }
                        }
                    }
                }
            }

            // Todos
            if (filter == 0 || filter == 1) {
                item { Text("Todos", style = MaterialTheme.typography.titleMedium) }
                if (state.todos.isEmpty()) {
                    item { EmptyCard("Noch keine Todos — tippe auf + unten rechts.") }
                } else {
                    items(state.todos, key = { it.id }) { todo ->
                        val prioColor = when (todo.priority) {
                            "urgent", "high" -> AmoledColors.Crimson
                            "medium" -> AmoledColors.Amber
                            else -> AmoledColors.Cyan
                        }
                        Card(
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = AmoledColors.Surface),
                            border = BorderStroke(1.dp, AmoledColors.Border)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(checked = todo.status == "done", onCheckedChange = { vm.toggleTodoDone(todo) })
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(todo.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                    if (todo.dueDate.isNotBlank()) {
                                        Text("Fällig: ${todo.dueDate}", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                                StatusBadge(todo.priority.uppercase(), prioColor)
                            }
                        }
                    }
                }
            }

            // Events
            if (filter == 0 || filter == 2) {
                item { Text("Anstehende Termine", style = MaterialTheme.typography.titleMedium) }
                if (state.events.isEmpty()) {
                    item { EmptyCard("Keine Termine in den nächsten 30 Tagen.") }
                } else {
                    items(state.events, key = { "${it.source}_${it.id}_${it.startIso}" }) { ev ->
                        Card(
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = AmoledColors.Surface),
                            border = BorderStroke(1.dp, AmoledColors.Border)
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(ev.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                    StatusBadge(ev.source.uppercase(), AmoledColors.Indigo)
                                }
                                Text(ev.startIso.replace('T', ' '), style = MaterialTheme.typography.bodySmall, color = AmoledColors.Cyan)
                                if (ev.location.isNotBlank()) Text("📍 ${ev.location}", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = { showAddSheet = true },
            containerColor = AmoledColors.Cyan,
            contentColor = Color(0xFF031525),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.align(Alignment.BottomEnd).padding(18.dp)
        ) {
            Icon(Icons.Default.Add, contentDescription = "Neu erstellen")
        }
    }

    if (showAddSheet) {
        PlanCreatorSheet(
            onDismiss = { showAddSheet = false },
            onAddTodo = { title, due, prio -> vm.addTodo(title, due, prio); showAddSheet = false },
            onAddEvent = { title, iso, dur, loc -> vm.addEvent(title, iso, dur, loc); showAddSheet = false },
            onAddTimer = { min, label -> vm.addTimer(min, label); showAddSheet = false }
        )
    }
}

@Composable
private fun PlanCreatorSheet(
    onDismiss: () -> Unit,
    onAddTodo: (String, String, String) -> Unit,
    onAddEvent: (String, String, Int, String) -> Unit,
    onAddTimer: (Int, String) -> Unit
) {
    var mode by remember { mutableIntStateOf(0) } // 0=Todo, 1=Termin, 2=Timer
    var title by remember { mutableStateOf("") }
    var extra by remember { mutableStateOf("") }
    var prio by remember { mutableStateOf("medium") }
    var durationStr by remember { mutableStateOf("10") }
    val defaultIso = remember { LocalDateTime.now().plusHours(1).format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")) }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = AmoledColors.Surface) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Neu planen", style = MaterialTheme.typography.titleLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Todo", "Termin", "Timer").forEachIndexed { i, lbl ->
                    FilterChip(selected = mode == i, onClick = { mode = i; title = ""; extra = if (i == 1) defaultIso else "" }, label = { Text(lbl) })
                }
            }
            when (mode) {
                0 -> {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Todo-Titel") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = extra, onValueChange = { extra = it }, label = { Text("Fällig (YYYY-MM-DD, optional)") }, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("low", "medium", "high", "urgent").forEach { p ->
                            FilterChip(selected = prio == p, onClick = { prio = p }, label = { Text(p) })
                        }
                    }
                    Button(onClick = { onAddTodo(title, extra, prio) }, enabled = title.isNotBlank(), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                        Text("Todo speichern")
                    }
                }
                1 -> {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Termin-Titel") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = extra.ifBlank { defaultIso }, onValueChange = { extra = it }, label = { Text("Start (YYYY-MM-DDTHH:MM)") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = durationStr, onValueChange = { durationStr = it }, label = { Text("Dauer (Minuten)") }, modifier = Modifier.fillMaxWidth())
                    Button(
                        onClick = { onAddEvent(title, extra.ifBlank { defaultIso }, durationStr.toIntOrNull() ?: 60, "") },
                        enabled = title.isNotBlank(),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Termin speichern") }
                }
                2 -> {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Timer-Label (z.B. Pasta, Fokus)") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = durationStr, onValueChange = { durationStr = it }, label = { Text("Dauer (Minuten)") }, modifier = Modifier.fillMaxWidth())
                    Button(
                        onClick = { onAddTimer(durationStr.toIntOrNull() ?: 10, title.ifBlank { "Timer" }) },
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Timer starten") }
                }
            }
        }
    }
}

// ── TAB 2: DOCS, NOTES, HABITS & MEMORY ──────────────────────────────────────

