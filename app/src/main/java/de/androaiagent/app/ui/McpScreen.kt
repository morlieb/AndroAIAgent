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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.androaiagent.app.core.agent.CategoryRisk
import de.androaiagent.app.core.agent.ToolCategoryDescriptor
import de.androaiagent.app.core.mcp.McpServerConfig

/**
 * Collapsible Progressive-Disclosure MCP Manager + External MCP Server Hub + Stage-1 Android Setup.
 */
@Composable
fun McpToolsSection(
    state: UiState,
    vm: MainViewModel,
    onRequestContactsPerm: () -> Unit,
    onPickSafFolder: () -> Unit,
    onRequestMediaPerm: () -> Unit = {}
) {
    var expandedCatId by remember { mutableStateOf<String?>(null) }
    var showAddServer by remember { mutableStateOf(false) }
    var srvName by remember { mutableStateOf("") }
    var srvUrl by remember { mutableStateOf("") }
    var srvToken by remember { mutableStateOf("") }
    var srvReadOnly by remember { mutableStateOf(true) }

    val stats = state.mcpStats
    val pinned = state.settings.pinnedCategories
    val disabled = state.settings.disabledCategories
    val isEn = state.settings.lang == "en"

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // 1. Live Token Budget Hero Card
        Card(
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = AmoledColors.Surface),
            border = BorderStroke(1.dp, AmoledColors.Cyan.copy(alpha = 0.5f))
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            if (isEn) "AndroAIAgent-MCP Context Router" else "AndroAIAgent-MCP Kontext-Router",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            if (isEn) "Folded categories save ~${stats.savingsPercent}% prompt tokens"
                            else "Eingeklappte Kategorien sparen ~${stats.savingsPercent}% Prompt-Tokens",
                            style = MaterialTheme.typography.bodySmall,
                            color = AmoledColors.Emerald
                        )
                    }
                    Switch(
                        checked = state.settings.progressiveMcpEnabled,
                        onCheckedChange = { on -> vm.updateSettings { it.copy(progressiveMcpEnabled = on) } }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            if (isEn) "Multi-Tool calling (up to ${de.androaiagent.app.core.agent.SchemaProtocol.MAX_BATCH_CALLS} independent calls per step)"
                            else "Multi-Tool-Calling (bis zu ${de.androaiagent.app.core.agent.SchemaProtocol.MAX_BATCH_CALLS} unabhängige Aufrufe pro Schritt)",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            if (isEn) "Independent tools run in one step; destructive/meta calls never batched."
                            else "Unabhängige Tools laufen in einem Schritt; destruktive/Meta-Aufrufe nie gebatcht.",
                            style = MaterialTheme.typography.bodySmall,
                            color = AmoledColors.TextSecondary
                        )
                    }
                    Switch(
                        checked = state.settings.multiToolEnabled,
                        onCheckedChange = { on -> vm.updateSettings { it.copy(multiToolEnabled = on) } }
                    )
                }

                val ratio = if (stats.fullSchemaTokens > 0) {
                    (stats.activeTokens.toFloat() / stats.fullSchemaTokens).coerceIn(0.02f, 1f)
                } else 0.05f
                LinearProgressIndicator(
                    progress = { ratio },
                    modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(6.dp)),
                    color = AmoledColors.Emerald,
                    trackColor = AmoledColors.SurfaceElevated
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        "${stats.activeTokens} Tok aktiv (statt ${stats.fullSchemaTokens} Tok JSON)",
                        style = MaterialTheme.typography.bodySmall,
                        color = AmoledColors.TextSecondary
                    )
                    StatusBadge("−${stats.savingsPercent}%", AmoledColors.Emerald)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusBadge("${stats.totalCategories} Kategorien", AmoledColors.Cyan)
                    StatusBadge("${stats.totalTools} Tools", AmoledColors.Indigo)
                    StatusBadge("Pin: ${pinned.size}/3", AmoledColors.Amber)
                    val kvLabel = if (state.loadedModel?.multiSeq == true) "seq_id=1 KV" else "Single-Seq"
                    val kvColor = if (state.loadedModel?.multiSeq == true) AmoledColors.Emerald else AmoledColors.TextMuted
                    StatusBadge(kvLabel, kvColor)
                    if (stats.taintBlockedCount > 0) {
                        StatusBadge("Taint-Block: ${stats.taintBlockedCount}", AmoledColors.Crimson)
                    }
                }
                HorizontalDivider(color = AmoledColors.Border.copy(alpha = 0.6f))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            if (isEn) "Isolated MCP Subagent (seq_id=1)" else "Isolierter MCP-Subagent (seq_id=1)",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            if (isEn) "Routes ambiguous goals in separate KV slot (0 MB extra RAM)"
                            else "Wählt Kategorien im eigenen KV-Slot (0 MB Extra-RAM)",
                            style = MaterialTheme.typography.labelSmall,
                            color = AmoledColors.TextSecondary
                        )
                    }
                    Switch(
                        checked = state.settings.mcpSubagentEnabled,
                        onCheckedChange = { on -> vm.updateSettings { it.copy(mcpSubagentEnabled = on) } }
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            if (isEn) "Ephemeral Menu Pruning" else "Ephemeres Menü-Pruning",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            if (isEn) "Removes old mcp_open/mcp_search turns for long-horizon jobs"
                            else "Entfernt alte mcp_open/mcp_search-Turns bei langen Aufgaben",
                            style = MaterialTheme.typography.labelSmall,
                            color = AmoledColors.TextSecondary
                        )
                    }
                    Switch(
                        checked = state.settings.ephemeralMcpPruning,
                        onCheckedChange = { on -> vm.updateSettings { it.copy(ephemeralMcpPruning = on) } }
                    )
                }
            }
        }

        // 2. Stage-1 Android Adapters & HyperOS Reliability Guide
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = AmoledColors.Surface),
            border = BorderStroke(1.dp, AmoledColors.Border)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (isEn) "Stage-1 Android Adapters & HyperOS" else "Stufe-1 Android-Adapter & HyperOS",
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    if (isEn) "API/Intent-first · No Accessibility, no Shizuku, no silent SMS."
                    else "API-/Intent-basiert · Kein Accessibility, kein Shizuku, kein stilles SMS.",
                    style = MaterialTheme.typography.bodySmall,
                    color = AmoledColors.TextSecondary
                )

                PermissionActionRow(
                    title = if (isEn) "Notification Reader (UNTRUSTED)" else "Benachrichtigungen lesen (UNTRUSTED)",
                    granted = state.hasNotifListener,
                    hint = "HyperOS: App-Info → ⋮ → Eingeschränkte Einstellungen zulassen",
                    onClick = { vm.openSettingsTarget("notification_listener") }
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (isEn) "Mask OTP/TAN codes in notifications" else "OTP/TAN-Codes automatisch maskieren",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Switch(
                        checked = state.settings.notifMaskSensitive,
                        onCheckedChange = { vm.setNotifMaskSensitive(it) }
                    )
                }

                PermissionActionRow(
                    title = if (isEn) "Contacts (for Draft Intents only)" else "Kontakte (nur für Entwurfs-Intents)",
                    granted = state.hasContactsPerm,
                    hint = "READ_CONTACTS · SMS/Mail/Anruf werden nie still gesendet",
                    onClick = onRequestContactsPerm
                )
                PermissionActionRow(
                    title = if (isEn) "Do Not Disturb Control (DND)" else "Nicht-stören-Freigabe (DND)",
                    granted = state.hasDndAccess,
                    hint = "ACCESS_NOTIFICATION_POLICY",
                    onClick = { vm.openSettingsTarget("dnd") }
                )
                PermissionActionRow(
                    title = if (isEn) "SAF Folder (Obsidian / Docs)" else "SAF-Ordner (Obsidian / Docs)",
                    granted = state.settings.safFolderUri.isNotBlank(),
                    hint = state.settings.safFolderName.ifBlank { "ACTION_OPEN_DOCUMENT_TREE · keine breite Speicher-Permission" },
                    onClick = onPickSafFolder
                )
                PermissionActionRow(
                    title = if (isEn) "Photos & Videos (Gallery Catalog)" else "Fotos & Videos (Galerie-Katalog)",
                    granted = state.hasMediaGalleryPerm,
                    hint = "READ_MEDIA_IMAGES / VIDEO / ACCESS_MEDIA_LOCATION · kein stilles Löschen",
                    onClick = onRequestMediaPerm
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (isEn) "Allow gentle device control" else "Sanfte Gerätesteuerung erlauben",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Switch(
                        checked = state.settings.deviceControlAllowed,
                        onCheckedChange = { on -> vm.updateSettings { it.copy(deviceControlAllowed = on) } }
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { vm.openSettingsTarget("hyperos_autostart") },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                    ) { Text("Autostart", fontSize = 11.sp) }
                    OutlinedButton(
                        onClick = { vm.openSettingsTarget("battery") },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                    ) { Text("Akku-Ausnahme", fontSize = 11.sp) }
                    OutlinedButton(
                        onClick = { vm.openSettingsTarget("app_info") },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                    ) { Text("App-Info", fontSize = 11.sp) }
                }
            }
        }

        // 3. Collapsible MCP Categories List
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                if (isEn) "MCP Categories (${state.mcpCategories.size})" else "MCP-Kategorien (${state.mcpCategories.size})",
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                if (isEn) "Tap to expand" else "Tippen zum Aufklappen",
                style = MaterialTheme.typography.labelSmall,
                color = AmoledColors.TextMuted
            )
        }

        state.mcpCategories.forEach { cat ->
            McpCategoryCard(
                cat = cat,
                isExpanded = expandedCatId == cat.id,
                isPinned = cat.id in pinned,
                isEnabled = cat.id !in disabled,
                isEn = isEn,
                onToggleExpand = { expandedCatId = if (expandedCatId == cat.id) null else cat.id },
                onTogglePin = { vm.toggleCategoryPinned(cat.id) },
                onToggleEnabled = { vm.toggleCategoryEnabled(cat.id) }
            )
        }

        // 4. External MCP Servers (Streamable HTTP)
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = AmoledColors.Surface),
            border = BorderStroke(1.dp, AmoledColors.Border)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            if (isEn) "External MCP Servers" else "Externe MCP-Server",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            if (isEn) "Streamable HTTP · Auto Read/Write split (≤6/group)"
                            else "Streamable HTTP · Auto Read/Write-Split (≤6/Gruppe)",
                            style = MaterialTheme.typography.bodySmall,
                            color = AmoledColors.TextSecondary
                        )
                    }
                    FilledTonalIconButton(onClick = { showAddServer = !showAddServer }) {
                        Icon(if (showAddServer) Icons.Default.Close else Icons.Default.Add, contentDescription = "MCP Server")
                    }
                }

                AnimatedVisibility(visible = showAddServer) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = srvName, onValueChange = { srvName = it },
                            label = { Text("Name (z.B. HomeAssistant)") },
                            singleLine = true, modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = srvUrl, onValueChange = { srvUrl = it },
                            label = { Text("Endpoint URL (https:// oder LAN)") },
                            singleLine = true, modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = srvToken, onValueChange = { srvToken = it },
                            label = { Text("Bearer Token (optional, verschlüsselt)") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true, modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Nur Lese-Tools importieren (empfohlen)", style = MaterialTheme.typography.bodySmall)
                            Switch(checked = srvReadOnly, onCheckedChange = { srvReadOnly = it })
                        }
                        Button(
                            onClick = {
                                if (srvName.isNotBlank() && srvUrl.isNotBlank()) {
                                    vm.addMcpServer(srvName, srvUrl, srvToken, srvReadOnly)
                                    srvName = ""; srvUrl = ""; srvToken = ""; showAddServer = false
                                }
                            },
                            enabled = srvName.isNotBlank() && srvUrl.isNotBlank(),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Server hinzufügen & testen") }
                    }
                }

                if (state.mcpServers.isEmpty()) {
                    Text(
                        if (isEn) "No external MCP server configured." else "Noch kein externer MCP-Server verbunden.",
                        style = MaterialTheme.typography.bodySmall,
                        color = AmoledColors.TextMuted
                    )
                } else {
                    state.mcpServers.forEach { srv ->
                        ExternalMcpRow(
                            srv = srv,
                            onSync = { vm.syncMcpServer(srv.id) },
                            onDelete = { vm.deleteMcpServer(srv.id) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun McpCategoryCard(
    cat: ToolCategoryDescriptor,
    isExpanded: Boolean,
    isPinned: Boolean,
    isEnabled: Boolean,
    isEn: Boolean,
    onToggleExpand: () -> Unit,
    onTogglePin: () -> Unit,
    onToggleEnabled: () -> Unit
) {
    val riskColor = when (cat.risk) {
        CategoryRisk.SAFE_READ -> AmoledColors.Emerald
        CategoryRisk.NORMAL -> AmoledColors.Cyan
        CategoryRisk.HIGH_RISK -> AmoledColors.Amber
    }
    val riskLabel = when (cat.risk) {
        CategoryRisk.SAFE_READ -> "READ"
        CategoryRisk.NORMAL -> "STD"
        CategoryRisk.HIGH_RISK -> "TAINT-LOCK"
    }
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isEnabled) AmoledColors.Surface else AmoledColors.Background
        ),
        border = BorderStroke(
            1.dp,
            when {
                isPinned && isEnabled -> AmoledColors.Amber.copy(alpha = 0.6f)
                isExpanded -> AmoledColors.Cyan.copy(alpha = 0.6f)
                else -> AmoledColors.Border
            }
        ),
        modifier = Modifier.fillMaxWidth().clickable { onToggleExpand() }
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
                        Text(
                            "${cat.title(if (isEn) "en" else "de")} (${cat.toolCount})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isEnabled) AmoledColors.TextPrimary else AmoledColors.TextMuted
                        )
                        StatusBadge(riskLabel, riskColor)
                        if (cat.isExternal) StatusBadge("EXT", AmoledColors.Indigo)
                    }
                    Text(
                        "${cat.summary(if (isEn) "en" else "de")} · ~${cat.foldedTokens} → ~${cat.openTokens} Tok",
                        style = MaterialTheme.typography.bodySmall,
                        color = AmoledColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onTogglePin, modifier = Modifier.size(32.dp)) {
                        Icon(
                            Icons.Default.PushPin,
                            contentDescription = "Anpinnen",
                            tint = if (isPinned) AmoledColors.Amber else AmoledColors.TextMuted,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Switch(
                        checked = isEnabled,
                        onCheckedChange = { onToggleEnabled() },
                        modifier = Modifier.padding(start = 2.dp)
                    )
                }
            }
            AnimatedVisibility(visible = isExpanded) {
                Surface(
                    color = AmoledColors.SurfaceElevated,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        cat.toolNames.forEach { tName ->
                            Text("• $tName", fontSize = 11.5.sp, color = AmoledColors.Cyan)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionActionRow(
    title: String,
    granted: Boolean,
    hint: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = AmoledColors.SurfaceElevated,
        modifier = Modifier.fillMaxWidth().clickable { onClick() }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                Text(hint, fontSize = 10.5.sp, color = AmoledColors.TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            StatusBadge(if (granted) "AKTIV" else "ÖFFNEN", if (granted) AmoledColors.Emerald else AmoledColors.Amber)
        }
    }
}

@Composable
private fun ExternalMcpRow(
    srv: McpServerConfig,
    onSync: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = AmoledColors.SurfaceElevated,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(srv.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "${srv.endpointUrl} · ${srv.lastToolCount} Tools",
                    fontSize = 10.5.sp,
                    color = AmoledColors.TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(srv.lastStatus, fontSize = 10.5.sp, color = Color(0xFF7DD3FC))
            }
            Row {
                IconButton(onClick = onSync, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Default.Sync, contentDescription = "Sync", tint = AmoledColors.Cyan, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = "Löschen", tint = AmoledColors.Crimson, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}
