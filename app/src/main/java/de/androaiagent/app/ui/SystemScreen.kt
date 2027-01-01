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
import de.androaiagent.app.AndroAIAgentApplication
import de.androaiagent.app.core.agent.ApprovalRequest
import de.androaiagent.app.core.config.EngineMode
import de.androaiagent.app.core.models.HuggingFaceHub
import de.androaiagent.app.core.security.ActionTier
import de.androaiagent.app.core.security.ApprovalTier
import de.androaiagent.app.core.security.HitlMode
import de.androaiagent.app.core.security.NetworkMode
import de.androaiagent.app.data.ChatMessageItem
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter


@Composable
fun LockScreen(onUnlockClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AmoledColors.Background),
        contentAlignment = Alignment.Center
    ) {
        Card(
            shape = RoundedCornerShape(28.dp),
            colors = CardDefaults.cardColors(containerColor = AmoledColors.Surface),
            border = BorderStroke(1.dp, AmoledColors.Border),
            modifier = Modifier.padding(24.dp).fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = AmoledColors.Cyan.copy(alpha = 0.15f),
                    modifier = Modifier.size(64.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Fingerprint, contentDescription = null, tint = AmoledColors.Cyan, modifier = Modifier.size(34.dp))
                    }
                }
                Text("AndroAIAgent", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "Biometrisch geschützter On-Device-Agent",
                    style = MaterialTheme.typography.bodySmall,
                    color = AmoledColors.TextMuted
                )
                Button(
                    onClick = onUnlockClick,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.LockOpen, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Entsperren")
                }
            }
        }
    }
}

@Composable
fun ApprovalBottomSheet(
    req: ApprovalRequest,
    onResult: (Boolean, String?) -> Unit
) {
    val formattedArgs = remember(req) { org.json.JSONObject(req.args).toString(2) }
    var editMode by remember(req) { mutableStateOf(false) }
    var editedJson by remember(req) { mutableStateOf(formattedArgs) }
    var typedPhrase by remember(req) { mutableStateOf("") }
    var remainingSec by remember(req) { mutableIntStateOf(if (req.requiresDoubleConfirmation) 3 else 0) }
    val requiredPhrase = req.confirmationPhrase.ifBlank { if (req.lang == "en") "TRASH" else "PAPIERKORB" }

    LaunchedEffect(req.approvalId, req.requiresDoubleConfirmation) {
        if (req.requiresDoubleConfirmation) {
            remainingSec = 3
            while (remainingSec > 0) {
                kotlinx.coroutines.delay(1000L)
                remainingSec--
            }
        }
    }
    val approveEnabled = !req.requiresDoubleConfirmation ||
        (remainingSec == 0 && typedPhrase.trim().equals(requiredPhrase, ignoreCase = true))

    ModalBottomSheet(
        onDismissRequest = { onResult(false, null) },
        containerColor = AmoledColors.Surface,
        dragHandle = { BottomSheetDefaults.DragHandle(color = AmoledColors.Border) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    shape = CircleShape,
                    color = (if (req.requiresDoubleConfirmation) AmoledColors.Crimson else if (req.tainted || req.sensitive) AmoledColors.Amber else AmoledColors.Cyan).copy(alpha = 0.15f),
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            if (req.requiresDoubleConfirmation) Icons.Default.DeleteForever else if (req.tainted || req.sensitive) Icons.Default.Warning else Icons.Default.VerifiedUser,
                            contentDescription = null,
                            tint = if (req.requiresDoubleConfirmation) AmoledColors.Crimson else if (req.tainted || req.sensitive) AmoledColors.Amber else AmoledColors.Cyan
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        if (req.requiresDoubleConfirmation) {
                            if (req.lang == "de") "Geschützte Lösch-Anfrage" else "Protected Trash Request"
                        } else {
                            if (req.lang == "de") "Aktion freigeben" else "Approve Action"
                        },
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(req.toolName, style = MaterialTheme.typography.labelMedium, color = AmoledColors.Cyan)
                }
                StatusBadge(
                    if (req.requiresDoubleConfirmation) "5-FACH SCHUTZ"
                    else if (req.sensitive) "${req.actionTier.labelDe} · SENSITIV"
                    else req.actionTier.labelDe,
                    if (req.sensitive || req.requiresDoubleConfirmation) AmoledColors.Crimson else AmoledColors.Amber
                )
            }

            if (req.requiresDoubleConfirmation) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = AmoledColors.Crimson.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, AmoledColors.Crimson.copy(alpha = 0.7f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            if (req.lang == "en") "5-Layer Media Delete Guard" else "5-fach Medien-Löschschutz aktiv",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = AmoledColors.Crimson
                        )
                        Text(
                            if (req.lang == "en") {
                                "Never auto-approved. After confirmation + biometric check, Android opens the 30-day Trash dialog. Type '$requiredPhrase' to unlock."
                            } else {
                                "Nie automatisch. Nach Freigabe + Biometrie folgt der 30-Tage-Android-Papierkorb-Dialog. Tippe '$requiredPhrase' zur Entsperrung."
                            },
                            fontSize = 11.5.sp,
                            color = AmoledColors.TextPrimary
                        )
                    }
                }
            } else if (req.tainted || req.warning.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = AmoledColors.Amber.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, AmoledColors.Amber.copy(alpha = 0.5f))
                ) {
                    Text(
                        req.warning.ifBlank { "Taint-Schutz aktiv: Externer / geteilter Inhalt im Kontext (Privilege-Drop aktiv). Parameter genau prüfen!" },
                        fontSize = 12.sp,
                        color = AmoledColors.Amber,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            Text(req.preview, style = MaterialTheme.typography.bodyMedium, color = AmoledColors.TextSecondary)

            if (editMode && !req.requiresDoubleConfirmation) {
                OutlinedTextField(
                    value = editedJson,
                    onValueChange = { editedJson = it },
                    label = { Text("Argumente (JSON)") },
                    textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 110.dp)
                )
            } else {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = AmoledColors.SurfaceElevated,
                    border = BorderStroke(1.dp, AmoledColors.Border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        formattedArgs,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        color = AmoledColors.TextSecondary,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            if (req.requiresDoubleConfirmation) {
                OutlinedTextField(
                    value = typedPhrase,
                    onValueChange = { typedPhrase = it },
                    label = {
                        Text(
                            if (req.lang == "en") "Type '$requiredPhrase' to confirm"
                            else "Zur Bestätigung '$requiredPhrase' eintippen"
                        )
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                TextButton(onClick = { editMode = !editMode }) {
                    Icon(if (editMode) Icons.Default.Visibility else Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (editMode) "Vorschau" else "Parameter bearbeiten")
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = { onResult(false, null) },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (req.lang == "de") "Ablehnen" else "Deny")
                }
                Button(
                    onClick = { onResult(true, if (editMode && !req.requiresDoubleConfirmation) editedJson else null) },
                    enabled = approveEnabled,
                    colors = if (req.requiresDoubleConfirmation) ButtonDefaults.buttonColors(
                        containerColor = AmoledColors.Crimson,
                        contentColor = Color.White
                    ) else ButtonDefaults.buttonColors(),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    val label = if (req.requiresDoubleConfirmation && remainingSec > 0) {
                        if (req.lang == "de") "Warten (${remainingSec}s)" else "Wait (${remainingSec}s)"
                    } else {
                        if (req.lang == "de") "Ausführen" else "Approve"
                    }
                    Text(label)
                }
            }
        }
    }
}

// ── TAB 0: CHAT & AGENT CONSOLE ──────────────────────────────────────────────


@Composable
fun SystemTab(
    state: UiState,
    vm: MainViewModel,
    onExportBackup: (String) -> Unit,
    onImportBackup: (String) -> Unit,
    onRequestContactsPerm: () -> Unit = {},
    onPickSafFolder: () -> Unit = {},
    onRequestMediaPerm: () -> Unit = {},
    onStartSpotifyAuth: (String) -> Unit = {},
    onRequestScreenCapture: () -> Unit = {},
    initialSection: Int = 0
) {
    var section by remember(initialSection) { mutableIntStateOf(initialSection) } // 0=Cron & Tasks, 1=14T Pro & HyperOS, 2=Sicherheit & Backup, 3=Externe API, 4=MCP & Tools
    var showCronSheet by remember { mutableStateOf(false) }
    val localContext = androidx.compose.ui.platform.LocalContext.current
    var backupPass by remember { mutableStateOf("") }
    var apiUrlInput by remember(state.settings.baseUrl) { mutableStateOf(state.settings.baseUrl) }
    var modelOverrideInput by remember(state.settings.modelOverride) { mutableStateOf(state.settings.modelOverride) }
    var apiKeyInput by remember { mutableStateOf("") }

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
                    listOf("Cron & Tasks", "14T Pro & HyperOS", "Sicherheit & Backup", "Cloud/API", "MCP & Tools", "Jobs ⚡").forEachIndexed { i, lbl ->
                        FilterChip(selected = section == i, onClick = { section = i }, label = { Text(lbl, fontSize = 12.sp) })
                    }
                }
            }

            when (section) {
                5 -> {
                    item { JobQueueSection(state = state, vm = vm) }
                }
                4 -> {
                    item {
                        McpToolsSection(
                            state = state,
                            vm = vm,
                            onRequestContactsPerm = onRequestContactsPerm,
                            onPickSafFolder = onPickSafFolder,
                            onRequestMediaPerm = onRequestMediaPerm
                        )
                    }
                }
                0 -> {
                    item { ScreenControlCard(state = state, onRequestScreenCapture = onRequestScreenCapture) }
                    item { Text("Cronjobs (${state.cronJobs.size})", style = MaterialTheme.typography.titleMedium) }
                    if (state.cronJobs.isEmpty()) {
                        item { EmptyCard("Noch keine Cronjobs. Tippe auf + für tägliche Briefings, Abgleiche oder Erinnerungen.") }
                    } else {
                        items(state.cronJobs, key = { it.id }) { job ->
                            Card(
                                shape = RoundedCornerShape(18.dp),
                                colors = CardDefaults.cardColors(containerColor = AmoledColors.Surface),
                                border = BorderStroke(1.dp, AmoledColors.Border)
                            ) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(job.name, style = MaterialTheme.typography.titleMedium)
                                            Text("${job.schedule} · ${job.actionType}", style = MaterialTheme.typography.bodySmall, color = AmoledColors.Cyan)
                                        }
                                        Switch(checked = job.enabled, onCheckedChange = { vm.toggleCron(job) })
                                    }
                                    if (job.lastStatus.isNotBlank()) {
                                        Text("Letzter Lauf: ${job.lastStatus}", style = MaterialTheme.typography.bodySmall)
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FilledTonalButton(onClick = { vm.runCronNow(job) }, shape = RoundedCornerShape(12.dp)) { Text("Jetzt ausführen", fontSize = 12.sp) }
                                        TextButton(onClick = { vm.deleteCron(job) }) { Text("Löschen", color = AmoledColors.Crimson, fontSize = 12.sp) }
                                    }
                                }
                            }
                        }
                    }

                    if (state.tasks.isNotEmpty()) {
                        item { Text("Langlauf-Tasks (${state.tasks.size})", style = MaterialTheme.typography.titleMedium) }
                        items(state.tasks, key = { it.id }) { task ->
                            Card(
                                shape = RoundedCornerShape(18.dp),
                                colors = CardDefaults.cardColors(containerColor = AmoledColors.Surface),
                                border = BorderStroke(1.dp, AmoledColors.Border)
                            ) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(task.goal, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                                        StatusBadge(task.status, if (task.status == "completed") AmoledColors.Emerald else AmoledColors.Amber)
                                    }
                                    Text("Schritt ${task.step}/${task.maxSteps}", style = MaterialTheme.typography.bodySmall)
                                    if (task.status.startsWith("paused")) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Button(
                                                onClick = { vm.resumeTask(task.id, extraTurns = state.settings.maxSteps.coerceAtLeast(10)) },
                                                shape = RoundedCornerShape(12.dp)
                                            ) { Text("Fortsetzen (+${state.settings.maxSteps.coerceAtLeast(10)})", fontSize = 12.sp) }
                                            OutlinedButton(
                                                onClick = { vm.resumeTask(task.id, extraTurns = 25) },
                                                shape = RoundedCornerShape(12.dp)
                                            ) { Text("+25", fontSize = 12.sp) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                1 -> {
                    item {
                        val tel = state.telemetry
                        Card(
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(containerColor = AmoledColors.Surface),
                            border = BorderStroke(1.dp, AmoledColors.Border)
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Telemetrie · ${tel.deviceModel}", style = MaterialTheme.typography.titleMedium)
                                val tempStr = if (!tel.temperatureC.isNaN()) "${String.format("%.1f", tel.temperatureC)}°C" else "n/a"
                                Text("Akku: ${tel.batteryPercent}% · Temp: $tempStr · Laden: ${if (tel.isCharging) "Ja" else "Nein"}", style = MaterialTheme.typography.bodySmall, color = AmoledColors.Cyan)
                                Text("RAM frei: ${tel.availRamMb / 1024.0} GB / ${tel.totalRamMb / 1024.0} GB".let {
                                    "RAM frei: ${String.format("%.1f", tel.availRamMb / 1024.0)} / ${String.format("%.1f", tel.totalRamMb / 1024.0)} GB"
                                }, style = MaterialTheme.typography.bodySmall)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    StatusBadge(if (tel.ignoringBatteryOpt) "Akku OK" else "Akku-Opt!", if (tel.ignoringBatteryOpt) AmoledColors.Emerald else AmoledColors.Amber)
                                    StatusBadge(if (tel.canExactAlarms) "Alarm OK" else "Exakt-Alarm!", if (tel.canExactAlarms) AmoledColors.Emerald else AmoledColors.Amber)
                                    StatusBadge(if (tel.hasCalendarWrite) "Kalender OK" else "Kalender?", if (tel.hasCalendarWrite) AmoledColors.Emerald else AmoledColors.Amber)
                                }
                            }
                        }
                    }

                    item {
                        Card(
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(containerColor = AmoledColors.Surface),
                            border = BorderStroke(1.dp, AmoledColors.Border)
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("HyperOS 2/3 Setup-Assistent", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Damit Timer, Cronjobs und GGUF-Downloads im Hintergrund nie beendet werden:",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = AmoledColors.TextSecondary
                                )
                                OutlinedButton(onClick = { vm.openBatterySettings() }, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                                    Text("1. Akku-Optimierung auf 'Keine Beschränkung'")
                                }
                                OutlinedButton(onClick = { vm.openAutostartSettings() }, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                                    Text("2. HyperOS Autostart aktivieren")
                                }
                                OutlinedButton(onClick = { vm.openExactAlarmSettings() }, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                                    Text("3. Exakte Alarme & Erinnerungen erlauben")
                                }
                            }
                        }
                    }

                    item { ScreenControlCard(state = state, onRequestScreenCapture = onRequestScreenCapture) }
                    item {
                        val cfg = state.settings
                        Card(
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(containerColor = AmoledColors.Surface),
                            border = BorderStroke(1.dp, AmoledColors.Border)
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Sprache & Agent-Verhalten", style = MaterialTheme.typography.titleMedium)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf("auto" to "Auto DE/EN", "de" to "Deutsch", "en" to "English").forEach { (code, lbl) ->
                                        FilterChip(selected = cfg.lang == code, onClick = { vm.updateSettings { it.copy(lang = code) } }, label = { Text(lbl, fontSize = 12.sp) })
                                    }
                                }
                                ToggleRow("Thermisches Pacing (40°C / 43.5°C)", cfg.thermalPacingEnabled) { v -> vm.updateSettings { it.copy(thermalPacingEnabled = v) } }
                                ToggleRow("Android-Kalender bidirektional syncen", cfg.syncAndroidCalendar) { v -> vm.updateSettings { it.copy(syncAndroidCalendar = v) } }
                                ToggleRow("Token-Streaming im Chat", cfg.streamEnabled) { v -> vm.updateSettings { it.copy(streamEnabled = v) } }
                                ToggleRow("Fast-Path (0-Latenz Timer/Notiz)", cfg.fastPathEnabled) { v -> vm.updateSettings { it.copy(fastPathEnabled = v) } }

                                HorizontalDivider(color = AmoledColors.Border)
                                var sysTurnsInput by remember(cfg.maxSteps) { mutableStateOf(cfg.maxSteps.toString()) }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Agent-Turns Limit (1–500)", style = MaterialTheme.typography.labelMedium, color = AmoledColors.Cyan)
                                    StatusBadge("${cfg.maxSteps} Turns", AmoledColors.Violet)
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    listOf(10, 25, 50, 100, 200).forEach { n ->
                                        FilterChip(
                                            selected = cfg.maxSteps == n,
                                            onClick = { sysTurnsInput = n.toString(); vm.setMaxSteps(n) },
                                            label = { Text("$n", fontSize = 11.sp) }
                                        )
                                    }
                                }
                                Slider(
                                    value = cfg.maxSteps.toFloat().coerceIn(1f, 500f),
                                    onValueChange = {
                                        val v = it.toInt().coerceIn(1, 500)
                                        sysTurnsInput = v.toString()
                                        vm.updateSettings { s -> s.copy(maxSteps = v) }
                                    },
                                    onValueChangeFinished = {
                                        vm.setMaxSteps(sysTurnsInput.toIntOrNull() ?: cfg.maxSteps)
                                    },
                                    valueRange = 1f..500f
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    OutlinedTextField(
                                        value = sysTurnsInput,
                                        onValueChange = { raw -> sysTurnsInput = raw.filter { it.isDigit() }.take(3) },
                                        label = { Text("Eigene Turn-Anzahl (1–500)") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Button(
                                        onClick = { vm.setMaxSteps((sysTurnsInput.toIntOrNull() ?: cfg.maxSteps).coerceIn(1, 500)) },
                                        shape = RoundedCornerShape(12.dp)
                                    ) { Text("OK") }
                                }

                                HorizontalDivider(color = AmoledColors.Border)
                                Text("Kontextfenster (nCtx · lokal max. 8K, Cloud bis 1M · Output unbegrenzt)", style = MaterialTheme.typography.labelMedium, color = AmoledColors.Cyan)
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    listOf(
                                        4096 to "4K",
                                        8192 to "8K",
                                        32768 to "32K",
                                        65536 to "64K",
                                        131072 to "128K",
                                        262144 to "256K",
                                        524288 to "512K",
                                        1048576 to "1M"
                                    ).forEach { (valCtx, lbl) ->
                                        FilterChip(
                                            selected = cfg.nCtx == valCtx,
                                            onClick = { vm.updateSettings { it.copy(nCtx = valCtx) } },
                                            label = { Text(lbl, fontSize = 11.sp) }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    item {
                        val cfg = state.settings
                        Card(
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(containerColor = AmoledColors.Surface),
                            border = BorderStroke(1.dp, AmoledColors.Indigo.copy(alpha = 0.4f))
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Sprachpipeline (STT & TTS)", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Streaming-Spracherkennung mit Offline-Vorzug, AudioFocus-Ducking, Barge-In & Hands-Free-Loop.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = AmoledColors.TextSecondary
                                )
                                ToggleRow("Antworten nach Spracheingabe vorlesen", cfg.voiceAutoSpeak) { v ->
                                    vm.updateSettings { it.copy(voiceAutoSpeak = v) }
                                }
                                ToggleRow("Hands-Free-Gesprächsloop als Standard", cfg.voiceHandsFreeLoop) { v ->
                                    vm.updateSettings { it.copy(voiceHandsFreeLoop = v) }
                                }
                                ToggleRow("Offline-STT bevorzugen (API 33+)", cfg.voicePreferOffline) { v ->
                                    vm.updateSettings { it.copy(voicePreferOffline = v) }
                                }
                                Text("Sprechgeschwindigkeit (TTS)", style = MaterialTheme.typography.labelMedium, color = AmoledColors.Cyan)
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    listOf(0.85f to "0.85×", 1.0f to "1.0×", 1.15f to "1.15×", 1.3f to "1.3×").forEach { (rate, lbl) ->
                                        FilterChip(
                                            selected = kotlin.math.abs(cfg.voiceSpeechRate - rate) < 0.04f,
                                            onClick = { vm.updateSettings { it.copy(voiceSpeechRate = rate) } },
                                            label = { Text(lbl, fontSize = 11.sp) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                2 -> {
                    item {
                        val cfg = state.settings
                        Card(
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(containerColor = AmoledColors.Surface),
                            border = BorderStroke(1.dp, AmoledColors.Border)
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                val activeTier = cfg.resolvedApprovalTier()
                                val tierColor = when (activeTier) {
                                    ApprovalTier.STRICT -> AmoledColors.Cyan
                                    ApprovalTier.PRODUCTIVITY -> AmoledColors.Emerald
                                    ApprovalTier.DEVICE -> AmoledColors.Indigo
                                    ApprovalTier.FULL -> AmoledColors.Amber
                                    ApprovalTier.UNRESTRICTED -> AmoledColors.Crimson
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Freigabestufensystem (Stufe 0–4)", style = MaterialTheme.typography.titleMedium)
                                    StatusBadge(activeTier.shortDe, tierColor)
                                }
                                Text(
                                    "Alle Aktionen bis zur gewählten Stufe laufen automatisch ohne Nutzerbestätigung. Höhere Stufen fragen weiterhin über das Freigabe-Sheet nach.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = AmoledColors.TextSecondary
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    ApprovalTier.entries.forEach { t ->
                                        FilterChip(
                                            selected = activeTier == t,
                                            onClick = { vm.setApprovalTier(t) },
                                            label = { Text(t.shortDe, fontSize = 11.sp) }
                                        )
                                    }
                                }
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = AmoledColors.SurfaceElevated,
                                    border = BorderStroke(1.dp, tierColor.copy(alpha = 0.4f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(activeTier.titleDe, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = tierColor)
                                        Text(activeTier.descDe, style = MaterialTheme.typography.bodySmall, color = AmoledColors.TextSecondary)
                                        HorizontalDivider(color = AmoledColors.Border.copy(alpha = 0.6f))
                                        val matrix = listOf(
                                            "Lesen (Status, Suche, Listen)" to activeTier.autoApproves(ActionTier.READ_ONLY, tainted = false),
                                            "App-Daten (Timer, Notiz, Todo, Kalender)" to activeTier.autoApproves(ActionTier.LOCAL_DATA, tainted = false),
                                            "Gerät & System (Notify, TTS, Uhr, Lampe)" to activeTier.autoApproves(ActionTier.DEVICE_SYSTEM, tainted = false),
                                            "Sensitiv (Löschen, DND, SMS/Mail-Entwurf)" to activeTier.autoApproves(ActionTier.SENSITIVE_EXTERNAL, tainted = false),
                                            "Nach UNTRUSTED_DATA (Taint-Schutz)" to activeTier.autoApproves(ActionTier.LOCAL_DATA, tainted = true)
                                        )
                                        matrix.forEach { (scopeLabel, isAuto) ->
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(scopeLabel, fontSize = 11.5.sp, color = AmoledColors.TextPrimary, modifier = Modifier.weight(1f))
                                                Text(
                                                    if (isAuto) "✓ Automatisch" else "🔒 Bestätigung",
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = if (isAuto) AmoledColors.Emerald else AmoledColors.Amber
                                                )
                                            }
                                        }
                                    }
                                }
                                if (activeTier == ApprovalTier.UNRESTRICTED) {
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = AmoledColors.Crimson.copy(alpha = 0.14f),
                                        border = BorderStroke(1.dp, AmoledColors.Crimson.copy(alpha = 0.55f)),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            "Achtung: Stufe 4 (Voll-Autonom) deaktiviert auch den Taint-Schutz nach externen/UNTRUSTED_DATA-Inhalten. Nur für kontrollierte Tests verwenden!",
                                            fontSize = 11.5.sp,
                                            color = AmoledColors.Crimson,
                                            modifier = Modifier.padding(10.dp)
                                        )
                                    }
                                }
                                HorizontalDivider(color = AmoledColors.Border)
                                ToggleRow("Biometrische App-Sperre", cfg.biometricAppLock) { v -> vm.updateSettings { it.copy(biometricAppLock = v) } }
                                ToggleRow("Biometrie bei sensitiven Aktionen", cfg.biometricSensitiveHitl) { v -> vm.updateSettings { it.copy(biometricSensitiveHitl = v) } }
                                ToggleRow("Screenshot-Schutz (FLAG_SECURE)", cfg.privacyFlagSecure) { v -> vm.updateSettings { it.copy(privacyFlagSecure = v) } }
                            }
                        }
                    }

                    item {
                        val cfg = state.settings
                        Card(
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(containerColor = AmoledColors.Surface),
                            border = BorderStroke(
                                1.dp,
                                if (cfg.allowMediaDelete) AmoledColors.Amber.copy(alpha = 0.6f) else AmoledColors.Emerald.copy(alpha = 0.5f)
                            )
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Medien-Löschschutz (5-fach)", style = MaterialTheme.typography.titleMedium)
                                    StatusBadge(
                                        if (cfg.allowMediaDelete) "ANFRAGEN AN" else "GESPERRT",
                                        if (cfg.allowMediaDelete) AmoledColors.Amber else AmoledColors.Emerald
                                    )
                                }
                                Text(
                                    "1) Standardmäßig komplett deaktiviert · 2) Taint-Sperre nach externen Daten · 3) Nie Auto-Freigabe (auch Stufe 4) · 4) 3s Countdown + 'PAPIERKORB' eintippen + Biometrie · 5) Max. 5 Dateien & nur 30-Tage-Android-Papierkorb.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = AmoledColors.TextSecondary
                                )
                                ToggleRow("Medien-Papierkorb-Anfragen erlauben", cfg.allowMediaDelete) { v ->
                                    vm.setAllowMediaDelete(v)
                                }
                            }
                        }
                    }

                    item {
                        Card(
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(containerColor = AmoledColors.Surface),
                            border = BorderStroke(1.dp, AmoledColors.Border)
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Verschlüsseltes Backup (PBKDF2 + AES-256-GCM)", style = MaterialTheme.typography.titleMedium)
                                OutlinedTextField(
                                    value = backupPass,
                                    onValueChange = { backupPass = it },
                                    label = { Text("Passphrase (min. 6 Zeichen)") },
                                    visualTransformation = PasswordVisualTransformation(),
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = { onExportBackup(backupPass) }, enabled = backupPass.length >= 6, shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f)) {
                                        Text("Exportieren")
                                    }
                                    OutlinedButton(onClick = { onImportBackup(backupPass) }, enabled = backupPass.length >= 6, shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f)) {
                                        Text("Importieren")
                                    }
                                }
                            }
                        }
                    }

                    item {
                        Card(
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(containerColor = AmoledColors.Surface),
                            border = BorderStroke(1.dp, if (state.auditChainOk) AmoledColors.Emerald.copy(alpha = 0.5f) else AmoledColors.Crimson)
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("SHA-256 Audit-Chain", style = MaterialTheme.typography.titleMedium)
                                    StatusBadge(if (state.auditChainOk) "VERIFIZIERT (${state.auditCount})" else "MANIPULATION!", if (state.auditChainOk) AmoledColors.Emerald else AmoledColors.Crimson)
                                }
                                state.auditEntries.take(8).forEach { e ->
                                    Text(
                                        "#${e.seq} ${e.toolName} [${e.policyDecision}] · ${e.entryHash.take(12)}…",
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 10.5.sp,
                                        color = AmoledColors.TextMuted
                                    )
                                }
                            }
                        }
                    }
                }

                3 -> {
                    item {
                        val cfg = state.settings
                        Card(
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(containerColor = AmoledColors.Surface),
                            border = BorderStroke(1.dp, AmoledColors.Border)
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Cloud LLM & Externe API (OpenRouter / LAN)", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Nutze OpenRouter (z.B. NVIDIA Nemotron 3.5 Super VL) zum Testen der agentischen Funktionen oder verbinde einen lokalen OpenAI-kompatiblen Server. Wechsel zur lokalen Apex Infer v16 Engine jederzeit mit 1 Tipp.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = AmoledColors.TextSecondary
                                )

                                // 1-tap provider presets
                                Text("Schnell-Presets", style = MaterialTheme.typography.labelMedium, color = AmoledColors.Cyan)
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    FilterChip(
                                        selected = apiUrlInput.contains("openrouter.ai", true) && modelOverrideInput == "nvidia/nemotron-3.5-super-vl",
                                        onClick = {
                                            apiUrlInput = "https://openrouter.ai/api/v1"
                                            modelOverrideInput = "nvidia/nemotron-3.5-super-vl"
                                            vm.setNetworkMode(NetworkMode.HTTPS_STRICT)
                                        },
                                        label = { Text("OpenRouter · Nemotron 3.5 Super", fontSize = 11.sp) }
                                    )
                                    FilterChip(
                                        selected = apiUrlInput.contains("openrouter.ai", true) && modelOverrideInput == "nvidia/nemotron-3.5-super-vl:free",
                                        onClick = {
                                            apiUrlInput = "https://openrouter.ai/api/v1"
                                            modelOverrideInput = "nvidia/nemotron-3.5-super-vl:free"
                                            vm.setNetworkMode(NetworkMode.HTTPS_STRICT)
                                        },
                                        label = { Text("OpenRouter · Nemotron 3.5 (Free)", fontSize = 11.sp) }
                                    )
                                    FilterChip(
                                        selected = apiUrlInput.contains("openrouter.ai", true) && modelOverrideInput == "deepseek/deepseek-v3.2",
                                        onClick = {
                                            apiUrlInput = "https://openrouter.ai/api/v1"
                                            modelOverrideInput = "deepseek/deepseek-v3.2"
                                            vm.setNetworkMode(NetworkMode.HTTPS_STRICT)
                                        },
                                        label = { Text("OpenRouter · DeepSeek V3.2", fontSize = 11.sp) }
                                    )
                                    FilterChip(
                                        selected = apiUrlInput.contains("127.0.0.1") || apiUrlInput.contains("localhost"),
                                        onClick = {
                                            apiUrlInput = "http://127.0.0.1:8080/v1"
                                            modelOverrideInput = ""
                                            vm.setNetworkMode(NetworkMode.LOCALHOST_ONLY)
                                        },
                                        label = { Text("Lokal (127.0.0.1)", fontSize = 11.sp) }
                                    )
                                }

                                OutlinedTextField(
                                    value = apiUrlInput,
                                    onValueChange = { apiUrlInput = it },
                                    label = { Text("Base URL (z.B. https://openrouter.ai/api/v1)") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )

                                OutlinedTextField(
                                    value = modelOverrideInput,
                                    onValueChange = { modelOverrideInput = it },
                                    label = { Text("Modell-ID (z.B. nvidia/nemotron-3.5-super-vl)") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    listOf(
                                        "nvidia/nemotron-3.5-super-vl",
                                        "nvidia/nemotron-3.5-super-vl:free",
                                        "deepseek/deepseek-v3.2",
                                        "deepseek/deepseek-r1",
                                        "nvidia/nemotron-3-super-120b-a12b",
                                        "nvidia/nemotron-3-ultra-550b-a55b:free"
                                    ).forEach { id ->
                                        SuggestionChip(
                                            onClick = { modelOverrideInput = id },
                                            label = { Text(id.substringAfter('/'), fontSize = 10.5.sp) }
                                        )
                                    }
                                }

                                Text("Agent-Turns für Cloud-Tests (aktuell: ${cfg.maxSteps})", style = MaterialTheme.typography.labelMedium, color = AmoledColors.Violet)
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    listOf(10, 25, 50, 100, 200).forEach { n ->
                                        FilterChip(
                                            selected = cfg.maxSteps == n,
                                            onClick = { vm.setMaxSteps(n) },
                                            label = { Text("$n Turns", fontSize = 11.sp) }
                                        )
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    listOf(
                                        NetworkMode.LOCALHOST_ONLY to "LOCALHOST",
                                        NetworkMode.PRIVATE_LAN_TAILSCALE to "LAN / TS",
                                        NetworkMode.HTTPS_STRICT to "HTTPS + Key"
                                    ).forEach { (m, label) ->
                                        FilterChip(
                                            selected = cfg.networkMode == m,
                                            onClick = { vm.setNetworkMode(m) },
                                            label = { Text(label, fontSize = 11.sp) }
                                        )
                                    }
                                }

                                OutlinedTextField(
                                    value = apiKeyInput,
                                    onValueChange = { apiKeyInput = it },
                                    label = {
                                        Text(
                                            if (cfg.hasApiKey) "API-Key gespeichert ✓ (neu zum Überschreiben)"
                                            else "OpenRouter / API-Key (sk-or-...)"
                                        )
                                    },
                                    visualTransformation = PasswordVisualTransformation(),
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )

                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    ToggleRow(
                                        label = "Reasoning / Thinking",
                                        checked = cfg.enableThinking,
                                        onCheckedChange = { enabled ->
                                            vm.updateSettings { it.copy(enableThinking = enabled) }
                                        }
                                    )
                                    Text(
                                        "Nemotron 3.5: AUS = schnelle Tool-Calls, AN = tiefes Reasoning",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = AmoledColors.TextMuted
                                    )
                                }

                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = {
                                            val cleanUrl = apiUrlInput.trim()
                                            val cleanModel = modelOverrideInput.trim()
                                            vm.updateSettings {
                                                it.copy(
                                                    baseUrl = cleanUrl,
                                                    modelOverride = cleanModel,
                                                    engineMode = EngineMode.EXTERNAL_OPENAI_API,
                                                    mockMode = false
                                                )
                                            }
                                            if (apiKeyInput.isNotBlank()) {
                                                vm.saveApiKey(apiKeyInput)
                                                apiKeyInput = ""
                                            }
                                            vm.testConnection()
                                        },
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) { Text("Cloud aktivieren & Testen") }

                                    if (cfg.engineMode == EngineMode.EXTERNAL_OPENAI_API) {
                                        OutlinedButton(
                                            onClick = { vm.setEngineMode(EngineMode.EMBEDDED_NATIVE) },
                                            shape = RoundedCornerShape(14.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        ) { Text("Zurück zu Apex Infer (Lokal)") }
                                    }
                                }
                                Text("Status: ${state.connectionStatus}", style = MaterialTheme.typography.bodySmall, color = AmoledColors.Cyan)
                            }
                        }
                    }

                    item {
                        val cfg = state.settings
                        var spotifyClientIdInput by remember(cfg.spotifyClientId) { mutableStateOf(cfg.spotifyClientId) }
                        Card(
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(containerColor = AmoledColors.Surface),
                            border = BorderStroke(
                                1.dp,
                                if (cfg.hasSpotifyAuth) AmoledColors.Emerald.copy(alpha = 0.5f) else AmoledColors.Border
                            )
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Spotify Web API & Connect", style = MaterialTheme.typography.titleMedium)
                                    StatusBadge(
                                        if (cfg.hasSpotifyAuth) "VERBUNDEN" else "OFFEN",
                                        if (cfg.hasSpotifyAuth) AmoledColors.Emerald else AmoledColors.Amber
                                    )
                                }
                                Text(
                                    "Playlists, Lieblingssongs, Top-Tracks, Wiedergabegeräte (Connect), Warteschlange & Jam-Queue. In deinem Spotify Developer Dashboard als Redirect URI exakt eintragen: androaiagent://spotify-callback",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = AmoledColors.TextSecondary
                                )
                                OutlinedTextField(
                                    value = spotifyClientIdInput,
                                    onValueChange = { spotifyClientIdInput = it },
                                    label = { Text("Spotify Client ID (PKCE, kein Secret nötig)") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Button(
                                        onClick = { onStartSpotifyAuth(spotifyClientIdInput) },
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(if (cfg.hasSpotifyAuth) "Neu verbinden" else "Mit Spotify verbinden")
                                    }
                                    if (cfg.hasSpotifyAuth) {
                                        OutlinedButton(
                                            onClick = { vm.testSpotifyConnection() },
                                            shape = RoundedCornerShape(14.dp)
                                        ) { Text("Testen") }
                                    }
                                }
                                if (cfg.hasSpotifyAuth) {
                                    TextButton(onClick = { vm.disconnectSpotify() }) {
                                        Text("Spotify trennen", color = AmoledColors.Crimson)
                                    }
                                }
                                Text("Spotify: ${state.spotifyStatus}", style = MaterialTheme.typography.bodySmall, color = AmoledColors.Cyan)
                            }
                        }
                    }

                    item {
                        val cfg = state.settings
                        var ncUrl by remember(cfg.nextcloudUrl) { mutableStateOf(cfg.nextcloudUrl) }
                        var ncUser by remember(cfg.nextcloudUser) { mutableStateOf(cfg.nextcloudUser) }
                        var ncBase by remember(cfg.nextcloudBasePath) { mutableStateOf(cfg.nextcloudBasePath) }
                        var ncPass by remember { mutableStateOf("") }
                        Card(
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(containerColor = AmoledColors.Surface),
                            border = BorderStroke(
                                1.dp,
                                if (cfg.hasNextcloudAuth) AmoledColors.Emerald.copy(alpha = 0.5f) else AmoledColors.Border
                            )
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Nextcloud WebDAV (Bilder hochladen)", style = MaterialTheme.typography.titleMedium)
                                    StatusBadge(
                                        if (cfg.hasNextcloudAuth) "KONFIGURIERT" else "OFFEN",
                                        if (cfg.hasNextcloudAuth) AmoledColors.Emerald else AmoledColors.Amber
                                    )
                                }
                                Text(
                                    "Bilder aus dem Galerie-Katalog werden sortiert nach <Basis>/<Jahr>/<Monat>/<Kategorie> hochgeladen, mit Analyse-Sidecar (.json) und Download-MD5-Verifikation. App-Passwort (Nextcloud → Einstellungen → Sicherheit) wird verschlüsselt gespeichert — nie das Hauptpasswort verwenden.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = AmoledColors.TextSecondary
                                )
                                OutlinedTextField(
                                    value = ncUrl, onValueChange = { ncUrl = it },
                                    label = { Text("Server-URL (z. B. https://nc.example.com)") },
                                    singleLine = true, modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = ncUser, onValueChange = { ncUser = it },
                                    label = { Text("Nutzername") },
                                    singleLine = true, modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = ncBase, onValueChange = { ncBase = it },
                                    label = { Text("Basis-Ordner") },
                                    singleLine = true, modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = ncPass, onValueChange = { ncPass = it },
                                    label = { Text("App-Passwort (leer lassen = unverändert)") },
                                    singleLine = true,
                                    visualTransformation = PasswordVisualTransformation(),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = {
                                            if (ncPass.isBlank()) {
                                                vm.saveNextcloudCredentials(ncUrl, ncUser, "", ncBase)
                                            } else {
                                                vm.saveNextcloudCredentials(ncUrl, ncUser, ncPass, ncBase)
                                                ncPass = ""
                                            }
                                        },
                                        enabled = ncUrl.isNotBlank() && ncUser.isNotBlank(),
                                        shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f)
                                    ) { Text("Speichern") }
                                    OutlinedButton(
                                        onClick = { vm.testNextcloud() },
                                        shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f)
                                    ) { Text("Verbindung testen") }
                                }
                                Text("Nextcloud: ${state.nextcloudStatus}", style = MaterialTheme.typography.bodySmall, color = AmoledColors.Cyan)
                            }
                        }
                    }
                }
            }
        }

        if (section == 0) {
            FloatingActionButton(
                onClick = { showCronSheet = true },
                containerColor = AmoledColors.Cyan,
                contentColor = Color(0xFF031525),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.align(Alignment.BottomEnd).padding(18.dp)
            ) {
                Icon(Icons.Default.AddAlarm, contentDescription = "Cronjob erstellen")
            }
        }
    }

    if (showCronSheet) {
        CronCreatorSheet(
            onDismiss = { showCronSheet = false },
            onAdd = { name, sched, action, payload -> vm.addCron(name, sched, action, payload); showCronSheet = false }
        )
    }
}

@Composable
private fun CronCreatorSheet(
    onDismiss: () -> Unit,
    onAdd: (String, String, String, String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var schedule by remember { mutableStateOf("daily 08:00") }
    var actionType by remember { mutableStateOf("daily_briefing") }
    var payload by remember { mutableStateOf("") }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = AmoledColors.Surface) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Neuer Cronjob", style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Name (z.B. Morgen-Briefing)") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = schedule, onValueChange = { schedule = it }, label = { Text("Zeitplan (daily 08:00 / every 60m / weekdays 07:30)") }, modifier = Modifier.fillMaxWidth())
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("daily_briefing", "reconcile", "auto_plan", "remind", "agent_goal").forEach { a ->
                    FilterChip(selected = actionType == a, onClick = { actionType = a }, label = { Text(a, fontSize = 11.sp) })
                }
            }
            if (actionType == "remind" || actionType == "agent_goal") {
                OutlinedTextField(value = payload, onValueChange = { payload = it }, label = { Text("Text / Agent-Ziel") }, modifier = Modifier.fillMaxWidth())
            }
            Button(
                onClick = { onAdd(name, schedule, actionType, payload) },
                enabled = name.isNotBlank(),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) { Text("Cronjob speichern") }
        }
    }
}

@Composable
private fun ScreenControlCard(state: UiState, onRequestScreenCapture: () -> Unit) {
    val localContext = androidx.compose.ui.platform.LocalContext.current
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = AmoledColors.Surface),
        border = BorderStroke(1.dp, AmoledColors.Crimson.copy(alpha = 0.45f))
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Bildschirmsteuerung (opt-in)", style = MaterialTheme.typography.titleMedium)
                StatusBadge(
                    if (state.screenCaptureActive) "AUFNAHME AKTIV" else if (state.screenCaptureWasGranted) "AUFNAHME ABGELAUFEN" else "AUFNAHME AUS",
                    if (state.screenCaptureActive) AmoledColors.Emerald else if (state.screenCaptureWasGranted) AmoledColors.Amber else AmoledColors.TextMuted
                )
            }
            Text(
                "Der Agent sieht den Bildschirm (UI-Baum) und bedient andere Apps per Tap, Eingabe und Navigation — nur mit deiner Freigabe je Aktion. Dazu: 1) Accessibility-Zugriff aktivieren, 2) Bildschirmaufnahme erlauben (einmalig). Im System-Dialog danach Geltungsbereich 'Gesamten Bildschirm teilen' wählen und auf 'Bildschirm teilen' tippen — nur so sieht der Agent auch Spiele (Canvas) und kann zwischen Apps wechseln. Die Aufnahme-Sitzung bleibt nur aktiv, solange die AndroAIAgent-App läuft — HyperOS beendet Hintergrund-Apps gern, dann bitte Schritt 2 erneut. Sensible Apps (Banken, Passwörter, Authenticator) sind immer gesperrt.",
                style = MaterialTheme.typography.bodySmall,
                color = AmoledColors.TextSecondary
            )
            OutlinedButton(
                onClick = {
                    val app = localContext.applicationContext as AndroAIAgentApplication
                    app.container.screenCapture.openAccessibilitySettings()
                },
                shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()
            ) { Text("1. Accessibility-Zugriff aktivieren") }
            OutlinedButton(
                onClick = onRequestScreenCapture,
                shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()
            ) { Text("2. Bildschirmaufnahme erlauben") }
            state.screenCaptureError?.let { err ->
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = AmoledColors.Crimson.copy(alpha = 0.12f)),
                    border = BorderStroke(1.dp, AmoledColors.Crimson.copy(alpha = 0.5f))
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Fehler beim Starten der Aufnahme:", style = MaterialTheme.typography.labelLarge, color = AmoledColors.Crimson)
                        Text(err, style = MaterialTheme.typography.bodySmall, color = AmoledColors.TextPrimary)
                        Text("Tipp: Dialog bis 'Bildschirm teilen' bestätigen und Schritt 2 direkt erneut versuchen.", style = MaterialTheme.typography.bodySmall, color = AmoledColors.TextSecondary)
                    }
                }
            }
            Text(
                "Tools: screen_see, screen_screenshot, screen_tap, screen_type, screen_swipe, screen_back, screen_home, screen_open_app.",
                style = MaterialTheme.typography.bodySmall,
                color = AmoledColors.Cyan
            )
        }
    }
}
