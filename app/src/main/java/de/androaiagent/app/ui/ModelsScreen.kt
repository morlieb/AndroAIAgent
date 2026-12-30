package de.androaiagent.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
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
import de.androaiagent.app.core.config.EngineMode
import de.androaiagent.app.core.models.HfGgufFile
import de.androaiagent.app.core.models.HuggingFaceHub
import de.androaiagent.app.core.models.RamFitLevel
import de.androaiagent.app.data.LocalModelItem
import kotlin.math.roundToInt

@Composable
fun GlobalDownloadBanner(
    dp: de.androaiagent.app.core.models.DownloadProgress,
    onCancel: () -> Unit
) {
    if (!dp.active) return
    val dlMb = dp.downloadedBytes / 1_048_576.0
    val totGb = dp.totalBytes / 1_073_741_824.0
    val pct = (dp.fraction * 100f).roundToInt().coerceIn(0, 100)
    Surface(
        color = Color(0xFF0A223A),
        border = BorderStroke(1.dp, AmoledColors.Cyan.copy(alpha = 0.65f)),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        dp.statusText.ifBlank { "Lade GGUF-Modell…" },
                        style = MaterialTheme.typography.labelSmall,
                        color = AmoledColors.Cyan
                    )
                    Text(
                        dp.displayName.ifBlank { dp.filename },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (dp.totalBytes > 0L) {
                        StatusBadge("$pct%", AmoledColors.Emerald)
                    }
                    IconButton(onClick = onCancel, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Pause/Abbrechen", tint = AmoledColors.TextPrimary, modifier = Modifier.size(18.dp))
                    }
                }
            }
            if (dp.totalBytes > 0L && dp.downloadedBytes > 0L) {
                LinearProgressIndicator(
                    progress = { dp.fraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                        .clip(RoundedCornerShape(6.dp)),
                    color = AmoledColors.Cyan,
                    trackColor = AmoledColors.SurfaceElevated
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                        .clip(RoundedCornerShape(6.dp)),
                    color = AmoledColors.Cyan,
                    trackColor = AmoledColors.SurfaceElevated
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    if (dp.totalBytes > 0L) "${String.format("%.0f", dlMb)} MB / ${String.format("%.2f", totGb)} GB"
                    else "${String.format("%.1f", dlMb)} MB geladen",
                    style = MaterialTheme.typography.bodySmall,
                    color = AmoledColors.TextSecondary
                )
                Text(
                    if (dp.speedMBps > 0.01) {
                        "${String.format("%.1f", dp.speedMBps)} MB/s" +
                            if (dp.etaSeconds > 0) " · ~${formatEta(dp.etaSeconds)}" else ""
                    } else "Verbinde…",
                    style = MaterialTheme.typography.bodySmall,
                    color = AmoledColors.Emerald
                )
            }
        }
    }
}

private fun formatEta(seconds: Long): String = when {
    seconds >= 3600 -> "${seconds / 3600}h ${(seconds % 3600) / 60}m"
    seconds >= 60 -> "${seconds / 60}m ${seconds % 60}s"
    else -> "${seconds}s"
}

@Composable
fun ModelsTab(
    state: UiState,
    vm: MainViewModel,
    onPickLocalGguf: () -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var showTuning by remember { mutableStateOf(false) }
    var showHfToken by remember { mutableStateOf(false) }
    var hfTokenInput by remember { mutableStateOf("") }

    val curated = remember { HuggingFaceHub.curatedXiaomi14TProModels() }
    val installedPaths = remember(state.localModels) { state.localModels.map { it.filename.lowercase() }.toSet() }
    val isEn = state.settings.lang == "en"

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 92.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Active Engine Hero Card
        item {
            ActiveEngineHeroCard(
                state = state,
                vm = vm,
                showTuning = showTuning,
                onToggleTuning = { showTuning = !showTuning }
            )
        }

        // 3. Installed Local Models + HF Token + SAF Import
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            if (isEn) "Installed Models (${state.localModels.size})" else "Installierte Modelle (${state.localModels.size})",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            if (isEn) "${String.format("%.1f", state.storageFreeGb)} GB free storage"
                            else "${String.format("%.1f", state.storageFreeGb)} GB Speicher frei",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(
                            onClick = { showHfToken = !showHfToken },
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                if (state.settings.hasHfToken) Icons.Default.Key else Icons.Default.LockOpen,
                                contentDescription = "HF Token",
                                modifier = Modifier.size(15.dp),
                                tint = if (state.settings.hasHfToken) AmoledColors.Emerald else AmoledColors.TextSecondary
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(if (state.settings.hasHfToken) "Token ✓" else "HF Token", fontSize = 11.5.sp)
                        }
                        OutlinedButton(
                            onClick = onPickLocalGguf,
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(".gguf", fontSize = 11.5.sp)
                        }
                    }
                }

                AnimatedVisibility(visible = showHfToken) {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = AmoledColors.Surface),
                        border = BorderStroke(1.dp, AmoledColors.BorderGlow)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = hfTokenInput,
                                onValueChange = { hfTokenInput = it },
                                label = { Text("hf_... (optional für Gated Repos)") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = {
                                    vm.saveHfToken(hfTokenInput)
                                    hfTokenInput = ""
                                    showHfToken = false
                                },
                                shape = RoundedCornerShape(14.dp)
                            ) { Text("OK") }
                        }
                    }
                }
            }
        }

        if (state.localModels.isEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = AmoledColors.Surface),
                    border = BorderStroke(1.dp, AmoledColors.Border)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Default.Memory, contentDescription = null, tint = AmoledColors.Cyan)
                        Text(
                            if (isEn) "No local GGUF installed yet. Pick a 1-tap flagship model below (Dory 2.0, Nanbeige, MiniCPM5, Qwen 4) or import a .gguf file."
                            else "Noch kein GGUF installiert. Lade unten mit 1 Tipp ein Flagship-Modell (Dory 2.0, Nanbeige, MiniCPM5, Qwen 4) oder importiere eine .gguf-Datei.",
                            style = MaterialTheme.typography.bodySmall,
                            color = AmoledColors.TextSecondary
                        )
                    }
                }
            }
        } else {
            items(state.localModels, key = { it.id }) { model ->
                InstalledModelCard(
                    model = model,
                    isActive = state.loadedModel?.path == model.filePath,
                    isLoading = state.isLoadingModel,
                    onLoad = { vm.loadLocalModel(model) },
                    onUnload = { vm.unloadLocalModel() },
                    onDelete = { vm.deleteLocalModel(model) }
                )
            }
        }

        // 4. Curated Multi-Flagship 1-Tap Picks
        item {
            Column(modifier = Modifier.padding(top = 6.dp)) {
                Text(
                    if (isEn) "Flagship Picks (1-Tap)" else "Top-Modelle für ARM64-Flagships (1-Tipp)",
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    if (isEn) "Apex Infer v16 · Runtime ARMv8.0+ / dotprod / i8mm + optional Vulkan 1.3 DP4A"
                    else "Apex Infer v16 · Runtime ARMv8.0+ / dotprod / i8mm + optionales Vulkan 1.3 DP4A",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        items(curated, key = { it.id }) { rec ->
            val alreadyInstalled = installedPaths.any { it.contains(rec.hfFilename.lowercase().removeSuffix(".gguf")) }
            val fitColor = when {
                rec.sizeGb <= 3.5 -> AmoledColors.Emerald
                rec.sizeGb <= 5.2 -> AmoledColors.Cyan
                else -> AmoledColors.Amber
            }
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = AmoledColors.Surface),
                border = BorderStroke(
                    1.dp,
                    if (rec.id == "nanbeige-4.3-3b-q4") AmoledColors.Cyan.copy(alpha = 0.65f) else AmoledColors.Border
                )
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(rec.displayName, style = MaterialTheme.typography.titleMedium)
                                StatusBadge(rec.quant, AmoledColors.Indigo)
                            }
                            Text(
                                "${String.format("%.2f", rec.sizeGb)} GB · ${rec.expectedTpsNote}",
                                style = MaterialTheme.typography.bodySmall,
                                color = fitColor
                            )
                        }
                        if (alreadyInstalled) {
                            StatusBadge(if (isEn) "INSTALLED" else "INSTALLIERT", AmoledColors.Emerald)
                        } else {
                            Button(
                                onClick = { vm.downloadCuratedModel(rec) },
                                enabled = !state.downloadProgress.active,
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (isEn) "Install" else "Laden", fontSize = 12.sp)
                            }
                        }
                    }
                    Text(
                        if (isEn) rec.roleEn else rec.roleDe,
                        style = MaterialTheme.typography.bodySmall,
                        color = AmoledColors.TextSecondary
                    )
                }
            }
        }

        // 5. Live Hugging Face GGUF Model Hub Explorer
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = AmoledColors.Surface),
                border = BorderStroke(1.dp, AmoledColors.Border)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Hugging Face GGUF Hub", style = MaterialTheme.typography.titleMedium)
                            Text(
                                if (isEn) "HTTPS-only allowlist · Chats stay 100% offline"
                                else "Nur HTTPS-Allowlist · Chats bleiben 100 % offline",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        TextButton(onClick = { showHfToken = !showHfToken }) {
                            Icon(
                                if (state.settings.hasHfToken) Icons.Default.Key else Icons.Default.LockOpen,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = if (state.settings.hasHfToken) AmoledColors.Emerald else AmoledColors.TextMuted
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(if (state.settings.hasHfToken) "Token ✓" else "HF Token", fontSize = 12.sp)
                        }
                    }

                    AnimatedVisibility(visible = showHfToken) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = hfTokenInput,
                                onValueChange = { hfTokenInput = it },
                                label = { Text("hf_... (optional für Gated Repos)") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = {
                                    vm.saveHfToken(hfTokenInput)
                                    hfTokenInput = ""
                                    showHfToken = false
                                },
                                shape = RoundedCornerShape(14.dp)
                            ) { Text("OK") }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("z.B. Nanbeige4.3-3B, Qwen3.5, Gemma-3, Llama-3.2…") },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.weight(1f)
                        )
                        FilledIconButton(
                            onClick = { vm.searchHf(searchQuery) },
                            enabled = searchQuery.isNotBlank() && !state.isSearchingHf
                        ) {
                            if (state.isSearchingHf) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Default.Search, contentDescription = "Search HF")
                            }
                        }
                    }

                    // Quick search chips
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf("Dory2.0-4B", "MiniCPM5", "Nanbeige4.3-3B", "Qwen4", "Qwen3.5", "Gemma-3", "Llama-3.2", "Granite", "LFM2.5").forEach { tag ->
                            SuggestionChip(
                                onClick = {
                                    searchQuery = tag
                                    vm.searchHf(tag)
                                },
                                label = { Text(tag, fontSize = 11.sp) }
                            )
                        }
                    }

                    // Search Results
                    state.hfSearchResults.forEach { repo ->
                        val expanded = state.hfExpandedRepo == repo.repoId
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = AmoledColors.SurfaceElevated,
                            border = BorderStroke(1.dp, if (expanded) AmoledColors.Cyan else AmoledColors.Border),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { vm.expandHfRepo(repo.repoId) }
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            repo.repoId,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            "↓ ${formatCount(repo.downloads)} · ♥ ${repo.likes}" +
                                                if (repo.gated) " · Gated" else "",
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                    Icon(
                                        if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                        contentDescription = null,
                                        tint = AmoledColors.TextMuted
                                    )
                                }

                                if (expanded) {
                                    if (state.isLoadingRepoFiles) {
                                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                    } else if (state.hfRepoFiles.isEmpty()) {
                                        Text(
                                            "Keine .gguf-Dateien gefunden.",
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    } else {
                                        state.hfRepoFiles.take(12).forEach { file ->
                                            HfFileRow(
                                                file = file,
                                                downloading = state.downloadProgress.active,
                                                onDownload = { vm.downloadHfFile(file) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ActiveEngineHeroCard(
    state: UiState,
    vm: MainViewModel,
    showTuning: Boolean,
    onToggleTuning: () -> Unit
) {
    val cfg = state.settings
    val loaded = state.loadedModel
    val totalRamGb = (state.telemetry.totalRamMb / 1024.0).coerceAtLeast(12.0)
    val usedRamGb = ((state.telemetry.totalRamMb - state.telemetry.availRamMb).coerceAtLeast(0L)) / 1024.0
    val ramFrac = (usedRamGb / totalRamGb).toFloat().coerceIn(0f, 1f)

    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = AmoledColors.Surface),
        border = BorderStroke(1.dp, if (loaded != null) AmoledColors.Cyan.copy(alpha = 0.55f) else AmoledColors.Border)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF0E1F38), AmoledColors.Surface)
                    )
                )
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Apex Infer v16 · Eingebaute Engine",
                        style = MaterialTheme.typography.labelMedium,
                        color = AmoledColors.Cyan
                    )
                    Text(
                        when {
                            state.isLoadingModel -> "Lade GGUF in RAM…"
                            loaded != null -> loaded.displayName
                            cfg.engineMode == EngineMode.DEMO_MOCK -> "Demo-Modus aktiv"
                            cfg.engineMode == EngineMode.EXTERNAL_OPENAI_API -> "Externe OpenAI-API"
                            else -> "Kein GGUF geladen"
                        },
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        state.detectedSoc.ifBlank { "ARM64 Multi-Flagship" },
                        style = MaterialTheme.typography.bodySmall,
                        color = AmoledColors.TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                GlowingStatusPill(
                    text = when {
                        loaded != null -> "BEREIT"
                        state.isLoadingModel -> "LÄDT"
                        cfg.engineMode == EngineMode.DEMO_MOCK -> "DEMO"
                        else -> "IDLE"
                    },
                    color = when {
                        loaded != null -> AmoledColors.Emerald
                        state.isLoadingModel -> AmoledColors.Amber
                        else -> AmoledColors.TextMuted
                    },
                    pulse = state.isLoadingModel || state.isBenchmarking
                )
            }

            // Engine Mode Selector Pills
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    Triple(EngineMode.EMBEDDED_NATIVE, "Nativ ARM64", Icons.Default.Memory),
                    Triple(EngineMode.DEMO_MOCK, "Demo", Icons.Default.AutoAwesome),
                    Triple(EngineMode.EXTERNAL_OPENAI_API, "Ext. API", Icons.Default.Hub)
                ).forEach { (mode, label, icon) ->
                    val selected = cfg.engineMode == mode
                    FilterChip(
                        selected = selected,
                        onClick = { vm.setEngineMode(mode) },
                        leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(15.dp)) },
                        label = { Text(label, fontSize = 11.sp) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Acceleration badges + live Dory 2.0 loop selector
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StatusBadge(state.activeIsaTier.ifBlank { "ARMv8.0+ Dispatch" }, AmoledColors.Cyan)
                StatusBadge(cfg.backendMode.uppercase(), AmoledColors.Indigo)
                StatusBadge("KV ${cfg.kvType.uppercase()}", AmoledColors.Emerald)
                StatusBadge("${cfg.decodeThreads}T", AmoledColors.Indigo)
                StatusBadge("PDA JSON-Schema", AmoledColors.Cyan)
                StatusBadge("seq_id=1 Route", AmoledColors.Violet)
            }
            if (loaded != null && loaded.doryMaxLoops > 1) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = AmoledColors.SurfaceElevated,
                    border = BorderStroke(1.dp, AmoledColors.Violet.copy(alpha = 0.4f))
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Dory 2.0 Loops (live)", style = MaterialTheme.typography.labelMedium, color = AmoledColors.Violet)
                            StatusBadge("k=${loaded.doryLoops}/${loaded.doryMaxLoops}", AmoledColors.Violet)
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            (1..loaded.doryMaxLoops.coerceAtMost(4)).forEach { k ->
                                FilterChip(
                                    selected = loaded.doryLoops == k,
                                    onClick = { vm.setDoryLoops(k) },
                                    label = { Text("${k}×", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }

            // RAM utilization bar
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        "RAM · ${String.format("%.1f", usedRamGb)} / ${String.format("%.0f", totalRamGb)} GB",
                        style = MaterialTheme.typography.bodySmall,
                        color = AmoledColors.TextSecondary
                    )
                    if (loaded != null) {
                        Text(
                            "${String.format("%.2f", loaded.sizeGb)} GB · ctx ${loaded.nCtx}",
                            style = MaterialTheme.typography.bodySmall,
                            color = AmoledColors.Cyan
                        )
                    }
                }
                LinearProgressIndicator(
                    progress = { ramFrac },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = if (ramFrac > 0.85f) AmoledColors.Amber else AmoledColors.Emerald,
                    trackColor = AmoledColors.SurfaceBright
                )
            }

            // Live Token/s Telemetry Row
            if (state.lastDecodeTps > 0.0 || state.lastPrefillTps > 0.0) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = AmoledColors.SurfaceElevated
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        MetricPill("Decode (tg)", "${String.format("%.1f", state.lastDecodeTps)} tok/s", AmoledColors.Emerald)
                        MetricPill("Prefill (pp)", "${String.format("%.1f", state.lastPrefillTps)} tok/s", AmoledColors.Cyan)
                        MetricPill(
                            "Eff. BW",
                            if (state.lastEffBwGbS > 0.1) "${String.format("%.1f", state.lastEffBwGbS)} GB/s" else "–",
                            AmoledColors.Indigo
                        )
                    }
                }
            }

            // Action Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { vm.runModelBenchmark() },
                    enabled = loaded != null && !state.isBenchmarking && !state.isBusy,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    if (state.isBenchmarking) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.Speed, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    Text("Benchmark", fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = onToggleTuning,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Engine-Tuning", fontSize = 12.sp)
                }
                if (loaded != null) {
                    FilledTonalIconButton(onClick = { vm.unloadLocalModel() }) {
                        Icon(Icons.Default.Eject, contentDescription = "Entladen")
                    }
                }
            }

            // Collapsible Multi-Flagship Apex Infer Tuning Panel
            AnimatedVisibility(visible = showTuning) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(AmoledColors.SurfaceElevated)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "Apex Infer · Backend & Hardware Tuning",
                        style = MaterialTheme.typography.labelMedium,
                        color = AmoledColors.Cyan
                    )
                    Text("Backend-Modus", style = MaterialTheme.typography.bodySmall, color = AmoledColors.TextSecondary)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("hybrid" to "Hybrid", "cpu" to "CPU", "vulkan" to "Vulkan").forEach { (key, label) ->
                            FilterChip(
                                selected = cfg.backendMode.equals(key, ignoreCase = true),
                                onClick = { vm.updateSettings { it.copy(backendMode = key) } },
                                label = { Text(label, fontSize = 11.sp) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    Text("KV-Cache Quantisierung", style = MaterialTheme.typography.bodySmall, color = AmoledColors.TextSecondary)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("q4_0" to "Q4_0 (schnell)", "q8_0" to "Q8_0 (präziser)").forEach { (key, label) ->
                            FilterChip(
                                selected = cfg.kvType == key,
                                onClick = { vm.updateSettings { it.copy(kvType = key, kvCacheQ8 = (key == "q8_0")) } },
                                label = { Text(label, fontSize = 11.sp) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    Text("Compute-Threads (z. B. 4× Cortex-X4): ${cfg.decodeThreads}", style = MaterialTheme.typography.bodySmall)
                    Slider(
                        value = cfg.decodeThreads.toFloat(),
                        onValueChange = { v -> vm.updateSettings { it.copy(decodeThreads = v.roundToInt()) } },
                        valueRange = 1f..8f,
                        steps = 6
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(2048, 4096, 6144, 8192).forEach { ctx ->
                            FilterChip(
                                selected = cfg.nCtx == ctx,
                                onClick = { vm.updateSettings { it.copy(nCtx = ctx) } },
                                label = { Text("${ctx / 1024}k", fontSize = 11.sp) }
                            )
                        }
                    }
                    if (loaded != null) {
                        Button(
                            onClick = { vm.reloadActiveModelWithTuning() },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Modell mit neuem Tuning neu laden")
                        }
                    }
                    if (state.hardwareInfo.isNotBlank()) {
                        Text(
                            state.hardwareInfo.take(260),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            color = AmoledColors.TextMuted
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricPill(label: String, value: String, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = color)
        Text(label, fontSize = 10.sp, color = AmoledColors.TextMuted)
    }
}

@Composable
private fun InstalledModelCard(
    model: LocalModelItem,
    isActive: Boolean,
    isLoading: Boolean,
    onLoad: () -> Unit,
    onUnload: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isActive) Color(0xFF0A2438) else AmoledColors.Surface
        ),
        border = BorderStroke(1.dp, if (isActive) AmoledColors.Emerald else AmoledColors.Border)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (isActive) AmoledColors.Emerald else AmoledColors.Border)
                    )
                    Text(
                        model.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    "${model.quant} · ${String.format("%.2f", model.sizeGb)} GB" +
                        if (model.lastTgTps > 0.0) " · ${String.format("%.1f", model.lastTgTps)} tok/s" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (model.lastTgTps > 0.0) AmoledColors.Emerald else AmoledColors.TextMuted
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (isActive) {
                    OutlinedButton(
                        onClick = onUnload,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) { Text("Entladen", fontSize = 11.sp) }
                } else {
                    Button(
                        onClick = onLoad,
                        enabled = !isLoading,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                    ) { Text("Laden", fontSize = 11.sp) }
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = "Löschen", tint = AmoledColors.Crimson)
                }
            }
        }
    }
}

@Composable
private fun HfFileRow(
    file: HfGgufFile,
    downloading: Boolean,
    onDownload: () -> Unit
) {
    val (fitLabel, fitColor) = when (file.ramFit) {
        RamFitLevel.OPTIMAL -> "Optimal" to AmoledColors.Emerald
        RamFitLevel.GOOD -> "Gut (12GB)" to AmoledColors.Cyan
        RamFitLevel.TIGHT -> "Knapp" to AmoledColors.Amber
        RamFitLevel.TOO_LARGE -> ">6.5 GB" to AmoledColors.Crimson
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(AmoledColors.Surface)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                file.filename,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (file.sizeBytes > 0) "${String.format("%.2f", file.sizeGb)} GB" else "GGUF",
                    fontSize = 11.sp,
                    color = AmoledColors.TextMuted
                )
                StatusBadge(file.quant, AmoledColors.Indigo)
                StatusBadge(fitLabel, fitColor)
            }
        }
        IconButton(onClick = onDownload, enabled = !downloading) {
            Icon(Icons.Default.Download, contentDescription = "Download", tint = AmoledColors.Cyan)
        }
    }
}

private fun formatCount(v: Long): String = when {
    v >= 1_000_000L -> String.format("%.1fM", v / 1_000_000.0)
    v >= 1_000L -> String.format("%.1fk", v / 1_000.0)
    else -> v.toString()
}
