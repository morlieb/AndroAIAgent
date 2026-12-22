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
fun StatusBadge(text: String, color: Color) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = color.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.45f))
    ) {
        Text(
            text = text,
            color = color,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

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
                    color = (if (req.tainted || req.sensitive) AmoledColors.Amber else AmoledColors.Cyan).copy(alpha = 0.15f),
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            if (req.tainted || req.sensitive) Icons.Default.Warning else Icons.Default.VerifiedUser,
                            contentDescription = null,
                            tint = if (req.tainted || req.sensitive) AmoledColors.Amber else AmoledColors.Cyan
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        if (req.lang == "de") "Aktion freigeben" else "Approve Action",
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(req.toolName, style = MaterialTheme.typography.labelMedium, color = AmoledColors.Cyan)
                }
                StatusBadge(if (req.sensitive) "SENSITIV" else "WRITE", if (req.sensitive) AmoledColors.Crimson else AmoledColors.Amber)
            }

            if (req.tainted || req.warning.isNotBlank()) {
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

            if (editMode) {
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

            TextButton(onClick = { editMode = !editMode }) {
                Icon(if (editMode) Icons.Default.Visibility else Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (editMode) "Vorschau" else "Parameter bearbeiten")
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
                    onClick = { onResult(true, if (editMode) editedJson else null) },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (req.lang == "de") "Ausführen" else "Approve")
                }
            }
        }
    }
}

// ── TAB 0: CHAT & AGENT CONSOLE ──────────────────────────────────────────────

@Composable
fun ChatTab(
    state: UiState,
    vm: MainViewModel,
    onVoiceInput: () -> Unit,
    onOpenModelsTab: () -> Unit
) {
    var input by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val curated = remember { HuggingFaceHub.curatedXiaomi14TProModels() }

    LaunchedEffect(state.messages.size, state.streamingText.length) {
        val target = state.messages.size + (if (state.isBusy) 1 else 0)
        if (target > 0) runCatching { listState.animateScrollToItem(target) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
    ) {
        // Compact Engine & Active Timer Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AssistChip(
                onClick = onOpenModelsTab,
                leadingIcon = {
                    Icon(
                        if (state.loadedModel != null) Icons.Default.Memory else Icons.Default.Download,
                        contentDescription = null,
                        tint = if (state.loadedModel != null) AmoledColors.Emerald else AmoledColors.Cyan,
                        modifier = Modifier.size(16.dp)
                    )
                },
                label = {
                    val text = when {
                        state.downloadProgress.active -> "Lädt ${(state.downloadProgress.fraction * 100).toInt()}%"
                        state.isLoadingModel -> "Lade GGUF…"
                        state.loadedModel != null -> buildString {
                            append(state.loadedModel.displayName.take(20))
                            if (state.lastDecodeTps > 0.0) append(" · ${String.format("%.1f", state.lastDecodeTps)} t/s")
                        }
                        state.settings.engineMode == EngineMode.DEMO_MOCK -> "Demo-Modus"
                        state.settings.engineMode == EngineMode.EXTERNAL_OPENAI_API -> "Externe API"
                        else -> "Modell laden"
                    }
                    Text(text, fontSize = 11.5.sp)
                }
            )
            state.timers.forEach { t ->
                val remSec = ((t.expiresAtMs - state.nowMs) / 1000L).coerceAtLeast(0L)
                val mm = remSec / 60
                val ss = remSec % 60
                AssistChip(
                    onClick = { vm.cancelTimer(t.id) },
                    leadingIcon = { Icon(Icons.Default.Timer, contentDescription = null, tint = AmoledColors.Amber, modifier = Modifier.size(15.dp)) },
                    label = { Text("${t.label} ${mm}:${String.format("%02d", ss)}", fontSize = 11.5.sp) }
                )
            }
            AssistChip(onClick = { vm.runDailyBriefing() }, label = { Text("Briefing", fontSize = 11.5.sp) })
            AssistChip(onClick = { vm.sendMessage("Gleiche meine Todos mit Terminen und Dokumenten ab") }, label = { Text("Abgleich", fontSize = 11.5.sp) })
            AssistChip(onClick = { vm.sendMessage("Stelle einen 10 Minuten Timer für Fokus") }, label = { Text("10m Timer", fontSize = 11.5.sp) })
            if (state.canUndo) {
                AssistChip(
                    onClick = { vm.undoLast() },
                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = null, modifier = Modifier.size(15.dp)) },
                    label = { Text("Undo", fontSize = 11.5.sp) }
                )
            }
            if (state.messages.isNotEmpty()) {
                AssistChip(onClick = { vm.clearChat() }, label = { Text("Leeren", fontSize = 11.5.sp) })
            }
        }

        // Pending Shared Text Banner
        state.pendingSharedContext?.let { shared ->
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = AmoledColors.Amber.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, AmoledColors.Amber.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Geteilter Text (UNTRUSTED): ${shared.take(70)}…",
                        fontSize = 12.sp,
                        color = AmoledColors.Amber,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { vm.dismissSharedContext() }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Verwerfen", tint = AmoledColors.Amber, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }

        // Message List
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 14.dp),
            contentPadding = PaddingValues(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 1-Tap Onboarding Card when no model is installed yet
            if (state.settings.engineMode == EngineMode.EMBEDDED_NATIVE &&
                state.localModels.isEmpty() &&
                !state.downloadProgress.active
            ) {
                item {
                    OnboardingQuickSetupCard(
                        onDownloadTop = { curated.firstOrNull { it.id == "nanbeige-4.3-3b-q4" }?.let { vm.downloadCuratedModel(it) } },
                        onDownloadTurbo = { curated.firstOrNull { it.id == "gemma-3-1b" }?.let { vm.downloadCuratedModel(it) } },
                        onDemoMode = { vm.setEngineMode(EngineMode.DEMO_MOCK) },
                        onOpenHub = onOpenModelsTab
                    )
                }
            } else if (state.messages.isEmpty()) {
                item {
                    Card(
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = AmoledColors.Surface),
                        border = BorderStroke(1.dp, AmoledColors.Border)
                    ) {
                        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Bereit auf deinem Xiaomi 14T Pro", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Frag mich auf Deutsch oder Englisch — z.B. Timer stellen, Notizen anlegen, PDFs mit Todos & Kalender abgleichen oder tägliche Cronjobs planen.",
                                style = MaterialTheme.typography.bodySmall,
                                color = AmoledColors.TextSecondary
                            )
                        }
                    }
                }
            }

            items(state.messages, key = { it.id }) { msg ->
                ChatBubble(msg = msg, onSpeak = { vm.speakText(msg.text) })
            }

            if (state.isBusy) {
                item {
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = AmoledColors.SurfaceElevated),
                        border = BorderStroke(1.dp, AmoledColors.Cyan.copy(alpha = 0.5f))
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = AmoledColors.Cyan)
                                    Text(
                                        state.liveStatus.ifBlank { "Lokale Inferenz…" },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = AmoledColors.Cyan
                                    )
                                }
                                TextButton(onClick = { vm.cancelGeneration() }) {
                                    Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(16.dp), tint = AmoledColors.Crimson)
                                    Spacer(Modifier.width(4.dp))
                                    Text("Stopp", color = AmoledColors.Crimson, fontSize = 12.sp)
                                }
                            }
                            if (state.streamingText.isNotBlank()) {
                                Text(state.streamingText, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }
        }

        // Modern Floating Pill Composer
        Surface(
            color = AmoledColors.Surface,
            tonalElevation = 3.dp,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            border = BorderStroke(1.dp, AmoledColors.Border)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalIconButton(onClick = onVoiceInput) {
                    Icon(Icons.Default.Mic, contentDescription = "Spracheingabe", tint = AmoledColors.Cyan)
                }
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = { Text("Aufgabe auf Deutsch oder Englisch…") },
                    shape = RoundedCornerShape(22.dp),
                    maxLines = 4,
                    modifier = Modifier.weight(1f)
                )
                AnimatedVisibility(visible = input.isNotBlank() && !state.isBusy) {
                    FilledTonalIconButton(
                        onClick = {
                            vm.enqueueJob(prompt = input, requiresCharging = true, maxSteps = 25, priority = "normal")
                            input = ""
                        }
                    ) {
                        Icon(Icons.Default.Bolt, contentDescription = "In Lade-Queue (25 Turns)", tint = AmoledColors.Amber)
                    }
                }
                FilledIconButton(
                    onClick = {
                        if (state.isBusy) {
                            vm.cancelGeneration()
                        } else if (input.isNotBlank()) {
                            vm.sendMessage(input)
                            input = ""
                        }
                    },
                    enabled = state.isBusy || input.isNotBlank(),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = if (state.isBusy) AmoledColors.Crimson else AmoledColors.Cyan,
                        contentColor = Color(0xFF031525)
                    )
                ) {
                    Icon(
                        if (state.isBusy) Icons.Default.Stop else Icons.AutoMirrored.Filled.Send,
                        contentDescription = if (state.isBusy) "Stopp" else "Senden"
                    )
                }
            }
        }
    }
}

@Composable
private fun OnboardingQuickSetupCard(
    onDownloadTop: () -> Unit,
    onDownloadTurbo: () -> Unit,
    onDemoMode: () -> Unit,
    onOpenHub: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = AmoledColors.Surface),
        border = BorderStroke(1.dp, AmoledColors.Cyan.copy(alpha = 0.55f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color(0xFF0E2340), AmoledColors.Surface)))
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            StatusBadge("ALL-IN-ONE · KEIN ABO NÖTIG", AmoledColors.Emerald)
            Text("Direkt-Start in 1 Tipp", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Die native ARM64 llama.cpp-Engine (KleidiAI + OpenMP + Q8_0 KV-Cache) ist bereits integriert. Lade ein optimiertes Modell für dein Xiaomi 14T Pro oder starte im Demo-Modus:",
                style = MaterialTheme.typography.bodySmall,
                color = AmoledColors.TextSecondary
            )
            Button(
                onClick = onDownloadTop,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Download, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Nanbeige 4.3 3B laden (#1 Agent · 2.79 GB)")
            }
            OutlinedButton(
                onClick = onDownloadTurbo,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Bolt, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Gemma 3 1B Turbo laden (0.81 GB · 23+ tok/s)")
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onOpenHub, modifier = Modifier.weight(1f)) {
                    Text("Hugging Face Hub")
                }
                TextButton(onClick = onDemoMode, modifier = Modifier.weight(1f)) {
                    Text("Demo-Modus testen")
                }
            }
        }
    }
}

@Composable
private fun ChatBubble(msg: ChatMessageItem, onSpeak: () -> Unit) {
    val isUser = msg.role == "user"
    var showTrace by remember(msg.id) { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start
    ) {
        Surface(
            shape = RoundedCornerShape(
                topStart = 20.dp,
                topEnd = 20.dp,
                bottomStart = if (isUser) 20.dp else 6.dp,
                bottomEnd = if (isUser) 6.dp else 20.dp
            ),
            color = if (isUser) Color(0xFF0E3A5D) else AmoledColors.Surface,
            border = BorderStroke(1.dp, if (isUser) AmoledColors.Cyan.copy(alpha = 0.5f) else AmoledColors.Border),
            modifier = Modifier.widthIn(max = 340.dp)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(msg.text, style = MaterialTheme.typography.bodyMedium)
                if (!isUser) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (msg.trace.isNotEmpty()) {
                            Text(
                                if (showTrace) "Trace ausblenden ▲" else "Agent-Trace (${msg.trace.size}) ▼",
                                fontSize = 11.sp,
                                color = AmoledColors.Cyan,
                                modifier = Modifier.clickable { showTrace = !showTrace }
                            )
                        } else {
                            Spacer(Modifier.width(1.dp))
                        }
                        IconButton(onClick = onSpeak, modifier = Modifier.size(26.dp)) {
                            Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = "Vorlesen", tint = AmoledColors.TextMuted, modifier = Modifier.size(16.dp))
                        }
                    }
                    AnimatedVisibility(visible = showTrace) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = AmoledColors.SurfaceElevated
                        ) {
                            Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                msg.trace.forEach { step ->
                                    Text("• $step", fontFamily = FontFamily.Monospace, fontSize = 10.5.sp, color = AmoledColors.TextMuted)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ── TAB 1: PLAN (TODOS, KALENDER, TIMER, ABGLEICH) ───────────────────────────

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

@Composable
fun DocsTab(
    state: UiState,
    vm: MainViewModel,
    onPickDocument: () -> Unit,
    onPickSafFolder: () -> Unit = {}
) {
    var query by remember { mutableStateOf("") }
    var showAddSheet by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
            contentPadding = PaddingValues(top = 12.dp, bottom = 92.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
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

@Composable
fun SystemTab(
    state: UiState,
    vm: MainViewModel,
    onExportBackup: (String) -> Unit,
    onImportBackup: (String) -> Unit,
    onRequestContactsPerm: () -> Unit = {},
    onPickSafFolder: () -> Unit = {},
    initialSection: Int = 0
) {
    var section by remember(initialSection) { mutableIntStateOf(initialSection) } // 0=Cron & Tasks, 1=14T Pro & HyperOS, 2=Sicherheit & Backup, 3=Externe API, 4=MCP & Tools
    var showCronSheet by remember { mutableStateOf(false) }
    var backupPass by remember { mutableStateOf("") }
    var apiUrlInput by remember(state.settings.baseUrl) { mutableStateOf(state.settings.baseUrl) }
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
                    listOf("Cron & Tasks", "14T Pro & HyperOS", "Sicherheit & Backup", "Externe API", "MCP & Tools", "Jobs ⚡").forEachIndexed { i, lbl ->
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
                            onPickSafFolder = onPickSafFolder
                        )
                    }
                }
                0 -> {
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
                                        Button(onClick = { vm.resumeTask(task.id) }, shape = RoundedCornerShape(12.dp)) { Text("Fortsetzen") }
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
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Härtung & HITL-Freigabe", style = MaterialTheme.typography.titleMedium)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    HitlMode.entries.forEach { m ->
                                        FilterChip(selected = cfg.hitlMode == m, onClick = { vm.setHitlMode(m) }, label = { Text(m.name, fontSize = 11.sp) })
                                    }
                                }
                                ToggleRow("Biometrische App-Sperre", cfg.biometricAppLock) { v -> vm.updateSettings { it.copy(biometricAppLock = v) } }
                                ToggleRow("Biometrie bei sensitiven Aktionen", cfg.biometricSensitiveHitl) { v -> vm.updateSettings { it.copy(biometricSensitiveHitl = v) } }
                                ToggleRow("Screenshot-Schutz (FLAG_SECURE)", cfg.privacyFlagSecure) { v -> vm.updateSettings { it.copy(privacyFlagSecure = v) } }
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
                                Text("Optional: Externer OpenAI-Server (LAN / Tailscale)", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Standardmäßig läuft alles lokal über die eingebaute ARM64 llama.cpp Engine. Optional kannst du hier einen eigenen llama-server oder PC-Endpoint anbinden:",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = AmoledColors.TextSecondary
                                )
                                OutlinedTextField(
                                    value = apiUrlInput,
                                    onValueChange = { apiUrlInput = it },
                                    label = { Text("Base URL (z.B. http://127.0.0.1:8080/v1)") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    NetworkMode.entries.forEach { m ->
                                        FilterChip(selected = cfg.networkMode == m, onClick = { vm.setNetworkMode(m) }, label = { Text(m.name.take(9), fontSize = 10.5.sp) })
                                    }
                                }
                                OutlinedTextField(
                                    value = apiKeyInput,
                                    onValueChange = { apiKeyInput = it },
                                    label = { Text(if (cfg.hasApiKey) "API-Key (gespeichert ✓ — neu zum Überschreiben)" else "API-Key (optional)") },
                                    visualTransformation = PasswordVisualTransformation(),
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = {
                                            vm.updateSettings { it.copy(baseUrl = apiUrlInput, engineMode = EngineMode.EXTERNAL_OPENAI_API, mockMode = false) }
                                            if (apiKeyInput.isNotBlank()) { vm.saveApiKey(apiKeyInput); apiKeyInput = "" }
                                            vm.testConnection()
                                        },
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.weight(1f)
                                    ) { Text("Speichern & Testen") }
                                }
                                Text("Status: ${state.connectionStatus}", style = MaterialTheme.typography.bodySmall, color = AmoledColors.Cyan)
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
private fun ToggleRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = AmoledColors.TextSecondary, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
fun EmptyCard(text: String) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = AmoledColors.Surface),
        border = BorderStroke(1.dp, AmoledColors.Border)
    ) {
        Text(text, style = MaterialTheme.typography.bodySmall, color = AmoledColors.TextMuted, modifier = Modifier.padding(14.dp))
    }
}
