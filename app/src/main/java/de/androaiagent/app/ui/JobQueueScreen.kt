package de.androaiagent.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.androaiagent.app.data.QueuedJobItem

/**
 * AMOLED Material 3 UI for the persistent charging-only Job Queue (10–50 agent turns).
 */
@Composable
fun JobQueueSection(
    state: UiState,
    vm: MainViewModel
) {
    var showCreateForm by remember { mutableStateOf(false) }
    var jobTitle by remember { mutableStateOf("") }
    var jobPrompt by remember { mutableStateOf("") }
    var requiresCharging by remember { mutableStateOf(true) }
    var maxSteps by remember { mutableFloatStateOf(25f) }
    var priority by remember { mutableStateOf("normal") }

    val tel = state.telemetry
    val pendingCount = state.queuedJobs.count { it.isPending || it.status == "waiting_approval" }
    val runningCount = state.queuedJobs.count { it.status == "running" }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // 1. Live Charger Status & Queue Hero Card
        Card(
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = AmoledColors.Surface),
            border = BorderStroke(
                1.dp,
                if (tel.isCharging) AmoledColors.Emerald.copy(alpha = 0.6f) else AmoledColors.Amber.copy(alpha = 0.45f)
            )
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Job-Warteschlange (Ladegerät)", style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (tel.isCharging) "⚡ Ladegerät aktiv (${tel.batteryPercent}%) — lange Jobs dürfen laufen"
                            else "Akku ${tel.batteryPercent}% — Lade-Jobs warten aufs Ladegerät",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (tel.isCharging) AmoledColors.Emerald else AmoledColors.Amber
                        )
                    }
                    FilledTonalIconButton(onClick = { showCreateForm = !showCreateForm }) {
                        Icon(if (showCreateForm) Icons.Default.Close else Icons.Default.Add, contentDescription = "Neuer Job")
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusBadge("Wartend: $pendingCount", AmoledColors.Cyan)
                    if (runningCount > 0) StatusBadge("Läuft: $runningCount", AmoledColors.Emerald)
                    StatusBadge("Bis 50 Turns", AmoledColors.Indigo)
                }
                if (pendingCount > 0) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { vm.runJobQueueNow(forceOverride = false) },
                            enabled = !state.isRunningJobQueue && tel.isCharging,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(if (tel.isCharging) "⚡ Queue starten" else "Wartet aufs Laden", fontSize = 12.sp)
                        }
                        if (state.queuedJobs.any { it.isTerminal }) {
                            OutlinedButton(
                                onClick = { vm.clearFinishedJobs() },
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text("Erledigte weg", fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }

        // 2. Add New Queued Job Form
        AnimatedVisibility(visible = showCreateForm) {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = AmoledColors.Surface),
                border = BorderStroke(1.dp, AmoledColors.Cyan.copy(alpha = 0.5f))
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Langen Job einreihen", style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(
                        value = jobTitle,
                        onValueChange = { jobTitle = it },
                        label = { Text("Titel (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = jobPrompt,
                        onValueChange = { jobPrompt = it },
                        label = { Text("Aufgabe / Ziel (z.B. alle Dokumente auswerten & Wochenplan bauen)") },
                        minLines = 2,
                        maxLines = 5,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Nur am Ladegerät ausführen", style = MaterialTheme.typography.bodyMedium)
                            Text("Pausiert sauber beim Abziehen", style = MaterialTheme.typography.bodySmall, color = AmoledColors.TextMuted)
                        }
                        Switch(checked = requiresCharging, onCheckedChange = { requiresCharging = it })
                    }
                    Column {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Max. Agent-Turns", style = MaterialTheme.typography.bodySmall)
                            Text("${maxSteps.toInt()} Turns", style = MaterialTheme.typography.bodySmall, color = AmoledColors.Cyan, fontWeight = FontWeight.SemiBold)
                        }
                        Slider(
                            value = maxSteps,
                            onValueChange = { maxSteps = it },
                            valueRange = 10f..50f,
                            steps = 7
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("high" to "Hoch", "normal" to "Normal", "low" to "Niedrig").forEach { (id, lbl) ->
                            FilterChip(
                                selected = priority == id,
                                onClick = { priority = id },
                                label = { Text(lbl, fontSize = 11.5.sp) }
                            )
                        }
                    }
                    Button(
                        onClick = {
                            if (jobPrompt.isNotBlank()) {
                                vm.enqueueJob(
                                    prompt = jobPrompt,
                                    title = jobTitle,
                                    requiresCharging = requiresCharging,
                                    maxSteps = maxSteps.toInt(),
                                    priority = priority
                                )
                                jobTitle = ""; jobPrompt = ""; showCreateForm = false
                            }
                        },
                        enabled = jobPrompt.isNotBlank(),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Bolt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("In Warteschlange speichern")
                    }
                }
            }
        }

        // 3. Job List
        if (state.queuedJobs.isEmpty()) {
            EmptyCard("Noch keine Jobs in der Warteschlange. Tippe oben auf +, um lange Aufgaben (10–50 Turns) fürs nächste Laden zu planen.")
        } else {
            state.queuedJobs.forEach { job ->
                QueuedJobCard(
                    job = job,
                    isCharging = tel.isCharging,
                    onRunNow = { force -> vm.runQueuedJobNow(job.id, forceOverride = force) },
                    onDelete = { vm.deleteQueuedJob(job.id) }
                )
            }
        }
    }
}

@Composable
private fun QueuedJobCard(
    job: QueuedJobItem,
    isCharging: Boolean,
    onRunNow: (Boolean) -> Unit,
    onDelete: () -> Unit
) {
    var expanded by remember(job.id) { mutableStateOf(false) }
    val (statusLabel, statusColor) = when (job.status) {
        "running" -> "LÄUFT" to AmoledColors.Emerald
        "completed" -> "FERTIG" to AmoledColors.Emerald
        "waiting_approval" -> "FREIGABE" to AmoledColors.Amber
        "paused_charging" -> "LADEN?" to AmoledColors.Amber
        "paused" -> "PAUSIERT" to AmoledColors.Cyan
        "failed" -> "FEHLER" to AmoledColors.Crimson
        else -> if (job.requiresCharging) "⚡ WARTET" to AmoledColors.Indigo else "WARTET" to AmoledColors.Cyan
    }
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = AmoledColors.Surface),
        border = BorderStroke(1.dp, if (job.status == "running") AmoledColors.Emerald.copy(alpha = 0.6f) else AmoledColors.Border),
        modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded }
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(job.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                StatusBadge(statusLabel, statusColor)
            }
            Text(job.prompt, style = MaterialTheme.typography.bodySmall, color = AmoledColors.TextSecondary, maxLines = if (expanded) 10 else 2, overflow = TextOverflow.Ellipsis)
            if (job.maxSteps > 0) {
                val frac = (job.currentStep.toFloat() / job.maxSteps).coerceIn(0f, 1f)
                LinearProgressIndicator(
                    progress = { frac },
                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(4.dp)),
                    color = if (job.status == "completed") AmoledColors.Emerald else AmoledColors.Cyan,
                    trackColor = AmoledColors.SurfaceElevated
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    "Schritt ${job.currentStep}/${job.maxSteps} · Prio: ${job.priority}",
                    fontSize = 11.sp,
                    color = AmoledColors.TextMuted
                )
                Text(
                    if (job.requiresCharging) "⚡ Nur ladend" else "Immer",
                    fontSize = 11.sp,
                    color = if (job.requiresCharging) AmoledColors.Amber else AmoledColors.Cyan
                )
            }
            if (job.resultText.isNotBlank() && (expanded || job.status == "completed" || job.status == "waiting_approval")) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = AmoledColors.SurfaceElevated,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        job.resultText.take(if (expanded) 2000 else 220),
                        fontSize = 11.5.sp,
                        color = AmoledColors.TextPrimary,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
            if (job.lastError.isNotBlank()) {
                Text("Hinweis: ${job.lastError}", fontSize = 11.sp, color = AmoledColors.Amber)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (job.status != "completed" && job.status != "running") {
                    val canRunClean = !job.requiresCharging || isCharging
                    FilledTonalButton(
                        onClick = { onRunNow(!canRunClean) },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            if (job.status == "waiting_approval") "Prüfen & Weiter"
                            else if (canRunClean) "Jetzt starten"
                            else "Trotzdem starten",
                            fontSize = 11.5.sp
                        )
                    }
                }
                TextButton(onClick = onDelete) {
                    Text("Löschen", color = AmoledColors.Crimson, fontSize = 11.5.sp)
                }
            }
        }
    }
}
