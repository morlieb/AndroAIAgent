package de.androaiagent.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.androaiagent.app.core.agent.SchemaProtocol
import de.androaiagent.app.core.config.EngineMode
import de.androaiagent.app.core.security.ApprovalTier
import de.androaiagent.app.data.ChatMessageItem
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val timeFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

private fun formatTok(tokens: Int): String = when {
    tokens >= 1000 -> {
        val k = tokens / 1000.0
        if (k >= 10.0) "${k.toInt()}k" else String.format("%.1fk", k)
    }
    else -> tokens.toString()
}

@Composable
fun ChatTab(
    state: UiState,
    vm: MainViewModel,
    onVoiceInput: () -> Unit,
    onOpenModels: () -> Unit = {},
    onOpenDrawer: () -> Unit = {},
    controlsExpanded: Boolean = false,
    onToggleControls: () -> Unit = {},
    onOpenMcpSettings: () -> Unit = {},
    onAttachImage: () -> Unit = {}
) {
    var input by remember { mutableStateOf("") }
    var showTurnConfig by remember { mutableStateOf(false) }
    var showTierConfig by remember { mutableStateOf(false) }
    var customTurnsInput by remember(state.settings.maxSteps) { mutableStateOf(state.settings.maxSteps.toString()) }
    val listState = rememberLazyListState()
    val context = LocalContext.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    val imeBottom = WindowInsets.ime.getBottom(density)

    val ctx = state.contextUsage
    val ctxColor = when {
        ctx.percent >= 85 -> AmoledColors.Crimson
        ctx.percent >= 65 -> AmoledColors.Amber
        else -> AmoledColors.Cyan
    }
    val activeTier = state.settings.resolvedApprovalTier()
    val tierColor = when (activeTier) {
        ApprovalTier.STRICT -> AmoledColors.Cyan
        ApprovalTier.PRODUCTIVITY -> AmoledColors.Emerald
        ApprovalTier.DEVICE -> AmoledColors.Indigo
        ApprovalTier.FULL -> AmoledColors.Amber
        ApprovalTier.UNRESTRICTED -> AmoledColors.Crimson
    }
    val activeSessionTitle = state.chatSessions.firstOrNull { it.id == state.activeSessionId }?.title ?: "Hauptchat"

    LaunchedEffect(state.messages.size, state.streamingText.length, state.isBusy, imeBottom, state.activeSessionId) {
        val total = state.messages.size + (if (state.isBusy) 1 else 0)
        if (total > 0) listState.animateScrollToItem(total - 1)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AmoledColors.Background)
    ) {
        // Ultra-slim single-line bar: active chat (left) + Options & Telemetry toggle (right)
        Surface(
            color = AmoledColors.Surface.copy(alpha = 0.72f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 34.dp)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(onClick = onOpenDrawer)
                            .padding(horizontal = 6.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(Icons.Default.Forum, contentDescription = "Alle Chats", tint = AmoledColors.Cyan, modifier = Modifier.size(13.dp))
                        Text(
                            activeSessionTitle.take(22),
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = AmoledColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (state.chatSessions.size > 1) {
                            Text(
                                "(${state.chatSessions.size})",
                                fontSize = 10.5.sp,
                                color = AmoledColors.TextMuted
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(onClick = onToggleControls)
                            .padding(horizontal = 6.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        val compactMeta = if (state.isBusy && ctx.currentStep > 0) {
                            "Turn ${ctx.currentStep}/${ctx.maxSteps} · ${ctx.percent}%"
                        } else {
                            "CTX ${ctx.percent}% · S${activeTier.level}"
                        }
                        Text(
                            compactMeta,
                            fontSize = 10.5.sp,
                            color = if (state.isBusy) AmoledColors.Cyan else AmoledColors.TextMuted,
                            maxLines = 1
                        )
                        Text(
                            "· Optionen",
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (controlsExpanded) AmoledColors.Cyan else AmoledColors.TextSecondary
                        )
                        Icon(
                            if (controlsExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                            contentDescription = if (controlsExpanded) "Einklappen" else "Aufklappen",
                            tint = if (controlsExpanded) AmoledColors.Cyan else AmoledColors.TextMuted,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
                if (state.isBusy && !controlsExpanded) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().height(2.dp),
                        color = AmoledColors.Cyan,
                        trackColor = Color.Transparent
                    )
                } else {
                    HorizontalDivider(thickness = 0.5.dp, color = AmoledColors.Border.copy(alpha = 0.7f))
                }
            }
        }

        // Collapsible Options & Telemetry Panel (collapsed by default for a clean chat viewport)
        AnimatedVisibility(visible = controlsExpanded) {
            Surface(
                color = AmoledColors.Surface,
                border = BorderStroke(0.5.dp, AmoledColors.Border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // 1. Multi-chat session strip
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            onClick = onOpenDrawer,
                            shape = RoundedCornerShape(999.dp),
                            color = AmoledColors.SurfaceElevated,
                            border = BorderStroke(0.75.dp, AmoledColors.BorderGlow)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.Default.Forum, contentDescription = "Alle Chats", tint = AmoledColors.Cyan, modifier = Modifier.size(13.dp))
                                Text("${state.chatSessions.size.coerceAtLeast(1)}", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = AmoledColors.Cyan)
                            }
                        }
                        state.chatSessions.take(8).forEach { s ->
                            val active = s.id == state.activeSessionId
                            Surface(
                                onClick = { vm.selectChatSession(s.id) },
                                shape = RoundedCornerShape(999.dp),
                                color = if (active) Color(0xFF0F2B4D) else AmoledColors.SurfaceElevated,
                                border = BorderStroke(
                                    width = if (active) 1.dp else 0.75.dp,
                                    color = if (active) AmoledColors.Cyan.copy(alpha = 0.7f) else AmoledColors.Border
                                )
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (s.pinned) {
                                        Icon(Icons.Default.PushPin, contentDescription = null, tint = AmoledColors.Amber, modifier = Modifier.size(11.dp))
                                    }
                                    Text(
                                        s.title.take(20),
                                        fontSize = 11.sp,
                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (active) AmoledColors.TextPrimary else AmoledColors.TextMuted,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                        Surface(
                            onClick = { vm.createNewChat() },
                            shape = RoundedCornerShape(999.dp),
                            color = AmoledColors.Cyan.copy(alpha = 0.14f),
                            border = BorderStroke(0.75.dp, AmoledColors.Cyan.copy(alpha = 0.55f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(Icons.Default.Add, contentDescription = "Neuer Chat", tint = AmoledColors.Cyan, modifier = Modifier.size(13.dp))
                                Text("Neu", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = AmoledColors.Cyan)
                            }
                        }
                    }

                    // 2. Telemetry & Control pills row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val temp = state.telemetry.temperatureC
                        val engineLabel = when (state.settings.engineMode) {
                            EngineMode.EXTERNAL_OPENAI_API -> {
                                val hostTag = if (state.settings.baseUrl.contains("openrouter.ai", true)) "OpenRouter" else "Cloud API"
                                val modelTag = state.settings.modelOverride.substringAfter('/').ifBlank { "Externe API" }
                                "$hostTag · $modelTag"
                            }
                            EngineMode.DEMO_MOCK -> "Demo-Modus"
                            EngineMode.EMBEDDED_NATIVE -> state.loadedModel?.displayName ?: "Kein Modell"
                        }
                        val engineActive = state.settings.engineMode == EngineMode.EXTERNAL_OPENAI_API || state.loadedModel != null
                        GlowingStatusPill(
                            text = engineLabel,
                            color = if (engineActive) AmoledColors.Emerald else AmoledColors.Amber,
                            pulse = state.isBusy
                        )
                        Box(modifier = Modifier.clickable {
                            showTurnConfig = !showTurnConfig
                            if (showTurnConfig) showTierConfig = false
                        }) {
                            StatusBadge(
                                if (state.isBusy && ctx.currentStep > 0) "Turn ${ctx.currentStep}/${ctx.maxSteps} ▾"
                                else "Max ${state.settings.maxSteps} Turns ▾",
                                AmoledColors.Violet
                            )
                        }
                        Box(modifier = Modifier.clickable {
                            showTierConfig = !showTierConfig
                            if (showTierConfig) showTurnConfig = false
                        }) {
                            StatusBadge("${activeTier.shortDe} ▾", tierColor)
                        }
                        if (state.settings.progressiveMcpEnabled && state.mcpStats.savingsPercent > 0) {
                            Box(modifier = Modifier.clickable(onClick = onOpenMcpSettings)) {
                                StatusBadge("MCP −${state.mcpStats.savingsPercent}%", AmoledColors.Indigo)
                            }
                        }
                        GlowingStatusPill(
                            text = if (state.auditChainOk) "SECURE" else "TAMPER!",
                            color = if (state.auditChainOk) AmoledColors.Emerald else AmoledColors.Crimson
                        )
                        StatusBadge(
                            "CTX ${ctx.percent}% · ${formatTok(ctx.usedTokens)}/${formatTok(ctx.maxTokens)}",
                            ctxColor
                        )
                        if (state.detectedSoc.isNotBlank()) {
                            StatusBadge(state.detectedSoc, AmoledColors.Cyan)
                        }
                        if (state.settings.engineMode == EngineMode.EMBEDDED_NATIVE && state.loadedModel != null && state.loadedModel.doryMaxLoops > 1) {
                            StatusBadge("Dory k=${state.loadedModel.doryLoops}/${state.loadedModel.doryMaxLoops}", AmoledColors.Violet)
                        }
                        if (state.lastDecodeTps > 0.0) {
                            StatusBadge("${String.format("%.1f", state.lastDecodeTps)} tok/s", AmoledColors.Emerald)
                        }
                        if (state.lastEffBwGbS > 0.1) {
                            StatusBadge("${String.format("%.1f", state.lastEffBwGbS)} GB/s", AmoledColors.Indigo)
                        }
                        if (!temp.isNaN() && temp > 0.0) {
                            StatusBadge(
                                "${String.format("%.1f", temp)}°C",
                                if (temp >= 41.0) AmoledColors.Crimson else AmoledColors.TextMuted
                            )
                        }
                    }

                    // 3. Inline Turn Limit Configurator (1..200)
                    AnimatedVisibility(visible = showTurnConfig) {
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = AmoledColors.SurfaceElevated),
                            border = BorderStroke(1.dp, AmoledColors.BorderGlow),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Agent-Turns anpassen (1–200)", style = MaterialTheme.typography.labelMedium, color = AmoledColors.TextPrimary)
                                    StatusBadge("${state.settings.maxSteps} Turns", AmoledColors.Violet)
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    listOf(10, 25, 50, 100, 200).forEach { n ->
                                        FilterChip(
                                            selected = state.settings.maxSteps == n,
                                            onClick = {
                                                customTurnsInput = n.toString()
                                                vm.setMaxSteps(n)
                                            },
                                            label = { Text("$n", fontSize = 11.sp) }
                                        )
                                    }
                                }
                                Slider(
                                    value = state.settings.maxSteps.toFloat().coerceIn(1f, 200f),
                                    onValueChange = {
                                        val v = it.toInt().coerceIn(1, 200)
                                        customTurnsInput = v.toString()
                                        vm.updateSettings { s -> s.copy(maxSteps = v) }
                                    },
                                    onValueChangeFinished = {
                                        val v = customTurnsInput.toIntOrNull() ?: state.settings.maxSteps
                                        vm.setMaxSteps(v)
                                    },
                                    valueRange = 1f..200f
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    OutlinedTextField(
                                        value = customTurnsInput,
                                        onValueChange = { raw -> customTurnsInput = raw.filter { it.isDigit() }.take(3) },
                                        label = { Text("Exakte Anzahl") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Button(
                                        onClick = {
                                            val parsed = customTurnsInput.toIntOrNull() ?: state.settings.maxSteps
                                            val clamped = parsed.coerceIn(1, 200)
                                            customTurnsInput = clamped.toString()
                                            vm.setMaxSteps(clamped)
                                            showTurnConfig = false
                                        },
                                        shape = RoundedCornerShape(12.dp)
                                    ) { Text("OK") }
                                }
                            }
                        }
                    }

                    // 4. Inline Approval Tier Configurator (Stufe 0–4)
                    AnimatedVisibility(visible = showTierConfig) {
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = AmoledColors.SurfaceElevated),
                            border = BorderStroke(1.dp, tierColor.copy(alpha = 0.55f)),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Freigabestufe wählen (0–4)", style = MaterialTheme.typography.labelMedium, color = AmoledColors.TextPrimary)
                                    StatusBadge(activeTier.shortDe, tierColor)
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    ApprovalTier.entries.forEach { t ->
                                        FilterChip(
                                            selected = activeTier == t,
                                            onClick = {
                                                vm.setApprovalTier(t)
                                                showTierConfig = false
                                            },
                                            label = { Text(t.shortDe, fontSize = 11.sp) }
                                        )
                                    }
                                }
                                Text(
                                    activeTier.descDe,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (activeTier == ApprovalTier.UNRESTRICTED) AmoledColors.Crimson else AmoledColors.TextSecondary
                                )
                            }
                        }
                    }

                    // 5. Context Utilization Bar + mid-run turn extension chips
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        LinearProgressIndicator(
                            progress = { (ctx.percent / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = ctxColor,
                            trackColor = AmoledColors.SurfaceElevated
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val srcTag = if (ctx.isExactFromApi) "API" else "est."
                            val compTag = if (ctx.compactedCount > 0) " · ${ctx.compactedCount}× komp." else ""
                            Text(
                                "Kontext: ${formatTok(ctx.usedTokens)} / ${formatTok(ctx.maxTokens)} (${ctx.percent}%) · $srcTag$compTag",
                                style = MaterialTheme.typography.labelSmall,
                                color = ctxColor
                            )
                            if (state.isBusy) {
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Box(modifier = Modifier.clickable { vm.extendActiveTurns(10) }) {
                                        StatusBadge("+10", AmoledColors.Emerald)
                                    }
                                    Box(modifier = Modifier.clickable { vm.extendActiveTurns(25) }) {
                                        StatusBadge("+25", AmoledColors.Cyan)
                                    }
                                }
                            }
                        }
                    }

                    // 6. Quick-action chips
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        QuickChip("Briefing", Icons.Default.WbSunny) { vm.runDailyBriefing() }
                        QuickChip("Abgleich", Icons.AutoMirrored.Filled.CompareArrows) { vm.runReconcile() }
                        QuickChip("Tag planen", Icons.Default.AutoFixHigh) { vm.runAutoPlanDay() }
                        QuickChip("10m Timer", Icons.Default.Timer) { vm.addTimer(10, "Timer") }
                        if (state.canUndo) {
                            QuickChip("Undo", Icons.AutoMirrored.Filled.Undo) { vm.undoLast() }
                        }
                        if (state.messages.isNotEmpty()) {
                            QuickChip("Leeren", Icons.Default.DeleteSweep) { vm.clearChat() }
                        }
                    }
                }
            }
        }

        // Contextual urgent banners (only shown when actually present)
        AnimatedVisibility(visible = !state.pendingSharedContext.isNullOrBlank()) {
            GlassSurfaceCard(
                accent = AmoledColors.Amber,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        StatusBadge("GETEILTER INHALT · UNTRUSTED_DATA", AmoledColors.Amber)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            state.pendingSharedContext.orEmpty().take(180),
                            style = MaterialTheme.typography.bodySmall,
                            color = AmoledColors.TextSecondary,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = { vm.dismissSharedContext() }) {
                        Icon(Icons.Default.Close, contentDescription = "Entfernen", tint = AmoledColors.Amber)
                    }
                }
            }
        }

        // Active tasks / timers mini bar (only shown when active timer or paused task exists)
        val activeTimers = state.timers.filter { it.status == "active" }
        val activeTask = state.tasks.firstOrNull {
            it.status in setOf("paused", "paused_waiting_model", "waiting_approval", "paused_thermal")
        }
        AnimatedVisibility(visible = activeTimers.isNotEmpty() || (activeTask != null && !state.isBusy)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                activeTimers.take(2).forEach { tm ->
                    val remSec = ((tm.expiresAtMs - state.nowMs) / 1000L).coerceAtLeast(0L)
                    GlowingStatusPill(
                        text = "⏱ ${remSec / 60}:${String.format("%02d", remSec % 60)} ${tm.label.take(12)}",
                        color = AmoledColors.Cyan
                    )
                }
                if (activeTask != null && !state.isBusy) {
                    AssistChip(
                        onClick = { vm.resumeTask(activeTask.id, extraTurns = 10) },
                        label = { Text("Fortsetzen (+10)", fontSize = 11.sp) },
                        leadingIcon = { Icon(Icons.Default.PlayArrow, null, modifier = Modifier.size(14.dp)) }
                    )
                    AssistChip(
                        onClick = { vm.resumeTask(activeTask.id, extraTurns = 25) },
                        label = { Text("+25 Turns", fontSize = 11.sp) }
                    )
                    AssistChip(
                        onClick = { vm.resumeTask(activeTask.id, extraTurns = 50) },
                        label = { Text("+50 Turns", fontSize = 11.sp) }
                    )
                }
            }
        }

        // Messages list
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(vertical = 8.dp)
        ) {
            if (state.messages.isEmpty() && !state.isBusy) {
                item {
                    OnboardingWelcomeCard(
                        state = state,
                        onOpenModels = onOpenModels,
                        onEnableDemo = { vm.setEngineMode(EngineMode.DEMO_MOCK) },
                        onQuickPrompt = { vm.sendMessage(it) }
                    )
                }
            }

            items(state.messages, key = { it.id }) { msg ->
                val displayMsg = if (msg.role != "user") {
                    SchemaProtocol.unwrapRawFinalAnswerIfPresent(msg.text)
                } else msg.text
                ChatBubble(
                    msg = msg,
                    displayText = displayMsg,
                    onSpeak = { vm.speakText(displayMsg) },
                    onCopy = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("AndroAIAgent", displayMsg))
                    }
                )
            }

            if (state.isBusy) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(0.92f),
                        shape = RoundedCornerShape(22.dp, 22.dp, 22.dp, 6.dp),
                        colors = CardDefaults.cardColors(containerColor = AmoledColors.Surface),
                        border = BorderStroke(1.dp, AmoledColors.Cyan.copy(alpha = 0.45f))
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(AmoledColors.AuroraBrush)
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            StreamingIndicator(state.liveStatus)
                            val previewText = SchemaProtocol.formatStreamingPreview(state.streamingText)
                            if (previewText.isNotBlank()) {
                                Text(
                                    previewText,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = AmoledColors.TextPrimary
                                )
                            }
                        }
                    }
                }
            }
        }

        // Live Voice Pipeline Bar (listening / RMS / speaking / hands-free)
        val vs = state.voiceState
        AnimatedVisibility(visible = vs.isListening || vs.isSpeaking || vs.handsFreeActive || !vs.errorMessage.isNullOrBlank()) {
            Surface(
                color = AmoledColors.SurfaceElevated,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(
                    1.dp,
                    when {
                        !vs.errorMessage.isNullOrBlank() -> AmoledColors.Amber.copy(alpha = 0.6f)
                        vs.isListening -> AmoledColors.Crimson.copy(alpha = 0.7f)
                        vs.isSpeaking -> AmoledColors.Cyan.copy(alpha = 0.7f)
                        else -> AmoledColors.Emerald.copy(alpha = 0.6f)
                    }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .padding(top = 4.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = when {
                            vs.isListening -> Icons.Default.GraphicEq
                            vs.isSpeaking -> Icons.AutoMirrored.Filled.VolumeUp
                            else -> Icons.Default.HeadsetMic
                        },
                        contentDescription = null,
                        tint = when {
                            vs.isListening -> AmoledColors.Crimson
                            vs.isSpeaking -> AmoledColors.Cyan
                            else -> AmoledColors.Emerald
                        },
                        modifier = Modifier.size(18.dp)
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        val label = when {
                            !vs.errorMessage.isNullOrBlank() -> vs.errorMessage
                            vs.isListening && vs.partialTranscript.isNotBlank() -> vs.partialTranscript
                            vs.isListening -> if (vs.offlineSttActive) "Höre zu (Offline-STT)…" else "Höre zu…"
                            vs.isSpeaking -> "Spricht Antwort… (Mikro = Unterbrechen)"
                            vs.handsFreeActive -> "Hands-Free aktiv"
                            else -> ""
                        }
                        Text(
                            label,
                            fontSize = 11.5.sp,
                            color = if (!vs.errorMessage.isNullOrBlank()) AmoledColors.Amber else AmoledColors.TextPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (vs.isListening) {
                            LinearProgressIndicator(
                                progress = { vs.rmsDb.coerceIn(0.05f, 1f) },
                                modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(4.dp)),
                                color = AmoledColors.Crimson,
                                trackColor = AmoledColors.Border
                            )
                        }
                    }
                    TextButton(
                        onClick = {
                            if (vs.isListening) vm.stopVoiceListening()
                            if (vs.isSpeaking) vm.stopSpeaking()
                            if (vs.handsFreeActive) vm.toggleHandsFreeVoice()
                            vm.clearVoiceError()
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text("Stopp", fontSize = 11.sp, color = AmoledColors.Crimson)
                    }
                }
            }
        }

        // Floating rounded pill composer
        Surface(
            color = AmoledColors.Surface,
            shape = RoundedCornerShape(28.dp),
            border = BorderStroke(
                1.dp,
                when {
                    vs.isListening -> AmoledColors.Crimson.copy(alpha = 0.65f)
                    state.isBusy -> AmoledColors.Cyan.copy(alpha = 0.55f)
                    else -> AmoledColors.Border
                }
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            // Attached-image preview (agent can see & analyse it on send)
            state.pendingImage?.let { img ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Image, contentDescription = null, tint = AmoledColors.Cyan, modifier = Modifier.size(18.dp))
                        Text(
                            "${img.name} · ${img.width}×${img.height} · ${img.byteSize / 1024} KB",
                            style = MaterialTheme.typography.bodySmall,
                            color = AmoledColors.TextPrimary,
                            maxLines = 1
                        )
                    }
                    IconButton(onClick = { vm.clearPendingImage() }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Bild entfernen", tint = AmoledColors.TextMuted, modifier = Modifier.size(16.dp))
                    }
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = {
                        when {
                            vs.isListening -> vm.stopVoiceListening()
                            vs.isSpeaking -> {
                                vm.stopSpeaking()
                                onVoiceInput()
                            }
                            else -> onVoiceInput()
                        }
                    },
                    modifier = Modifier.size(38.dp)
                ) {
                    Icon(
                        if (vs.isListening) Icons.Default.GraphicEq else Icons.Default.Mic,
                        contentDescription = if (vs.isListening) "Aufnahme stoppen" else "Spracheingabe",
                        tint = if (vs.isListening) AmoledColors.Crimson else AmoledColors.Indigo
                    )
                }
                IconButton(
                    onClick = { vm.toggleHandsFreeVoice() },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        Icons.Default.HeadsetMic,
                        contentDescription = "Hands-Free Sprachmodus",
                        tint = if (vs.handsFreeActive) AmoledColors.Emerald else AmoledColors.TextMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(
                    onClick = onAttachImage,
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        Icons.Default.Image,
                        contentDescription = "Bild an den Agenten senden",
                        tint = if (state.pendingImage != null) AmoledColors.Cyan else AmoledColors.TextMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
                TextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = {
                        Text(
                            if (vs.isListening) "Sprich jetzt…" else "Nachricht an AndroAIAgent…",
                            color = AmoledColors.TextMuted,
                            fontSize = 14.sp
                        )
                    },
                    modifier = Modifier.weight(1f),
                    maxLines = 4,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        focusedTextColor = AmoledColors.TextPrimary,
                        unfocusedTextColor = AmoledColors.TextPrimary,
                        cursorColor = AmoledColors.Cyan
                    )
                )
                Spacer(Modifier.width(4.dp))
                AnimatedVisibility(
                    visible = state.isBusy,
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    IconButton(
                        onClick = { vm.cancelGeneration() },
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(AmoledColors.Crimson.copy(alpha = 0.18f))
                    ) {
                        Icon(Icons.Default.Stop, contentDescription = "Stopp", tint = AmoledColors.Crimson)
                    }
                }
                if (!state.isBusy) {
                    val canSend = input.isNotBlank() || state.pendingImage != null
                    IconButton(
                        onClick = {
                            if (canSend) {
                                vm.sendMessage(input.trim())
                                input = ""
                            }
                        },
                        enabled = canSend,
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(
                                if (canSend) AmoledColors.Cyan else AmoledColors.SurfaceElevated
                            )
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Send,
                            contentDescription = "Senden",
                            tint = if (canSend) Color(0xFF031525) else AmoledColors.TextMuted,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        color = AmoledColors.Surface,
        border = BorderStroke(1.dp, AmoledColors.Border)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(icon, contentDescription = null, tint = AmoledColors.Cyan, modifier = Modifier.size(14.dp))
            Text(label, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = AmoledColors.TextSecondary)
        }
    }
}

@Composable
private fun OnboardingWelcomeCard(
    state: UiState,
    onOpenModels: () -> Unit,
    onEnableDemo: () -> Unit,
    onQuickPrompt: (String) -> Unit
) {
    AuroraHeroCard(highlighted = state.loadedModel != null) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(AmoledColors.AccentGradient),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = Color(0xFF031525), modifier = Modifier.size(24.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("AndroAIAgent × Apex Infer", style = MaterialTheme.typography.titleLarge)
                Text(
                    state.detectedSoc.ifBlank { "Offline-First ARM64 KI-Agent" },
                    style = MaterialTheme.typography.bodySmall,
                    color = AmoledColors.Cyan
                )
            }
        }
        Text(
            "Angetrieben von der eingebauten Apex Infer v16 Engine (Runtime-ISA-Dispatch ARMv8.0+ / dotprod / i8mm, optionales Vulkan 1.3 DP4A, striktes PDA JSON-Schema-Decoding & isoliertes seq_id=1 MCP-Routing).",
            style = MaterialTheme.typography.bodySmall,
            color = AmoledColors.TextSecondary
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            StatusBadge("${if (state.mcpStats.totalTools > 0) state.mcpStats.totalTools else 66} MCP Tools", AmoledColors.Indigo)
            StatusBadge("16-KB Aligned", AmoledColors.Emerald)
            StatusBadge("Zero Cloud", AmoledColors.Cyan)
            if (state.activeIsaTier.isNotBlank()) {
                StatusBadge(state.activeIsaTier, AmoledColors.Violet)
            }
        }
        if (state.loadedModel == null && state.settings.engineMode == EngineMode.EMBEDDED_NATIVE) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onOpenModels,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Modell wählen", fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = onEnableDemo,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Demo testen", fontSize = 12.sp)
                }
            }
        }
        HorizontalDivider(color = AmoledColors.Border.copy(alpha = 0.7f))
        Text("Schnellstart", style = MaterialTheme.typography.labelSmall, color = AmoledColors.TextMuted)
        listOf(
            "Erstelle eine kurze Tagesübersicht und prüfe meine offenen Todos.",
            "Setze einen Timer auf 5 Minuten für Tee.",
            "Suche in meinen Notizen nach wichtigen Fristen."
        ).forEach { sample ->
            Surface(
                onClick = { onQuickPrompt(sample) },
                shape = RoundedCornerShape(14.dp),
                color = AmoledColors.SurfaceElevated.copy(alpha = 0.75f),
                border = BorderStroke(0.75.dp, AmoledColors.Border)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(sample, style = MaterialTheme.typography.bodySmall, color = AmoledColors.TextPrimary, modifier = Modifier.weight(1f))
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, tint = AmoledColors.Cyan, modifier = Modifier.size(14.dp))
                }
            }
        }
    }
}

@Composable
private fun ChatImage(path: String) {
    var bitmap by remember(path) { mutableStateOf<android.graphics.Bitmap?>(null) }
    var showFull by remember(path) { mutableStateOf(false) }
    LaunchedEffect(path) {
        bitmap = withContext(Dispatchers.IO) {
            runCatching {
                val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = 2 }
                android.graphics.BitmapFactory.decodeFile(path, opts)
            }.getOrNull()
        }
    }
    val bmp = bitmap ?: return
    androidx.compose.foundation.Image(
        bitmap = bmp.asImageBitmap(),
        contentDescription = "Bild",
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 300.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable { showFull = true },
        contentScale = ContentScale.Fit
    )
    if (showFull) {
        androidx.compose.ui.window.Dialog(onDismissRequest = { showFull = false }) {
            androidx.compose.foundation.Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "Bild vergrößert",
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp)),
                contentScale = ContentScale.Fit
            )
        }
    }
}

@Composable
private fun ChatBubble(
    msg: ChatMessageItem,
    displayText: String = msg.text,
    onSpeak: () -> Unit,
    onCopy: () -> Unit
) {
    val isUser = msg.role == "user"
    var traceExpanded by remember(msg.id) { mutableStateOf(false) }
    val timeStr = runCatching {
        Instant.ofEpochMilli(msg.createdAtMs).atZone(ZoneId.systemDefault()).format(timeFmt)
    }.getOrDefault("")

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        Surface(
            modifier = Modifier.widthIn(max = 328.dp),
            shape = if (isUser) {
                RoundedCornerShape(22.dp, 22.dp, 6.dp, 22.dp)
            } else {
                RoundedCornerShape(22.dp, 22.dp, 22.dp, 6.dp)
            },
            color = if (isUser) Color.Transparent else AmoledColors.Surface,
            border = BorderStroke(
                width = 1.dp,
                color = if (isUser) AmoledColors.Cyan.copy(alpha = 0.35f) else AmoledColors.Border
            )
        ) {
            Column(
                modifier = Modifier
                    .then(
                        if (isUser) Modifier.background(AmoledColors.UserBubbleGradient)
                        else Modifier.background(AmoledColors.Surface)
                    )
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                if (msg.imagePath.isNotBlank()) {
                    ChatImage(msg.imagePath)
                }
                Text(
                    text = displayText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = AmoledColors.TextPrimary
                )
                AnimatedVisibility(visible = !isUser && traceExpanded && msg.trace.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = AmoledColors.Background.copy(alpha = 0.65f),
                        border = BorderStroke(0.5.dp, AmoledColors.Border),
                        modifier = Modifier.fillMaxWidth().padding(top = 2.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 7.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            msg.trace.forEachIndexed { idx, step ->
                                Text(
                                    text = "${idx + 1}. $step",
                                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    lineHeight = 13.5.sp,
                                    color = AmoledColors.TextSecondary
                                )
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (timeStr.isNotBlank()) {
                            Text(timeStr, fontSize = 10.sp, color = AmoledColors.TextMuted)
                        }
                        if (!isUser && msg.trace.isNotEmpty()) {
                            val label = if (msg.trace.size == 1) "1 Schritt" else "${msg.trace.size} Schritte"
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable { traceExpanded = !traceExpanded }
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    label,
                                    fontSize = 10.sp,
                                    color = if (traceExpanded) AmoledColors.Cyan else AmoledColors.TextMuted
                                )
                                Icon(
                                    if (traceExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                    contentDescription = if (traceExpanded) "Schritte einklappen" else "Schritte anzeigen",
                                    tint = if (traceExpanded) AmoledColors.Cyan else AmoledColors.TextMuted,
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                        }
                    }
                    if (!isUser) {
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            IconButton(onClick = onCopy, modifier = Modifier.size(26.dp)) {
                                Icon(Icons.Default.ContentCopy, contentDescription = "Kopieren", tint = AmoledColors.TextMuted, modifier = Modifier.size(14.dp))
                            }
                            IconButton(onClick = onSpeak, modifier = Modifier.size(26.dp)) {
                                Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = "Vorlesen", tint = AmoledColors.Cyan, modifier = Modifier.size(15.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}
