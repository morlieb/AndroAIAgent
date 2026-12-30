package de.androaiagent.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.androaiagent.app.data.ChatSessionItem
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val sessionTimeFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
private val sessionDateFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.")

private fun formatSessionTimestamp(ms: Long): String = runCatching {
    val dt = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
    if (dt.toLocalDate() == LocalDate.now()) dt.format(sessionTimeFmt) else dt.format(sessionDateFmt)
}.getOrDefault("")

/**
 * Mobile Hermes-style multi-chat session drawer with search, pinning, rename, delete,
 * and 1-tap creation of isolated conversation threads.
 */
@Composable
fun ChatSessionsDrawer(
    sessions: List<ChatSessionItem>,
    activeSessionId: String,
    onSelectSession: (String) -> Unit,
    onNewChat: () -> Unit,
    onRenameSession: (String, String) -> Unit,
    onTogglePinSession: (String) -> Unit,
    onDeleteSession: (String) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<ChatSessionItem?>(null) }
    var renameInput by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<ChatSessionItem?>(null) }

    val filtered = remember(sessions, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) sessions
        else sessions.filter {
            it.title.lowercase().contains(q) ||
                it.preview.lowercase().contains(q) ||
                it.modelHint.lowercase().contains(q)
        }
    }

    ModalDrawerSheet(
        drawerContainerColor = AmoledColors.Background,
        drawerContentColor = AmoledColors.TextPrimary,
        modifier = Modifier.width(308.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Obsidian-Aurora Header
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Color.Transparent,
                border = BorderStroke(1.dp, AmoledColors.BorderGlow)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(AmoledColors.AuroraBrush)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(AmoledColors.AccentGradient),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Default.AutoAwesome,
                                contentDescription = null,
                                tint = Color(0xFF031525),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Chats · AndroAIAgent", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${sessions.size} Threads · isolierter Verlauf",
                                style = MaterialTheme.typography.bodySmall,
                                color = AmoledColors.Cyan
                            )
                        }
                    }
                    Button(
                        onClick = onNewChat,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AmoledColors.Cyan,
                            contentColor = Color(0xFF031525)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Neuer Chat", fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            // Search chats
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Chats durchsuchen…", fontSize = 13.sp, color = AmoledColors.TextMuted) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = AmoledColors.TextMuted, modifier = Modifier.size(18.dp)) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "Leeren", modifier = Modifier.size(16.dp))
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )

            // Sessions list
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (filtered.isEmpty()) {
                    item {
                        EmptyCard(
                            if (query.isBlank()) "Noch keine Chats vorhanden."
                            else "Keine Treffer für „$query“."
                        )
                    }
                } else {
                    items(filtered, key = { it.id }) { session ->
                        val isActive = session.id == activeSessionId
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = if (isActive) Color(0xFF0F2340) else AmoledColors.Surface,
                            border = BorderStroke(
                                width = if (isActive) 1.2.dp else 0.75.dp,
                                color = if (isActive) AmoledColors.Cyan.copy(alpha = 0.75f) else AmoledColors.Border
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectSession(session.id) }
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (session.pinned) {
                                        Icon(
                                            Icons.Default.PushPin,
                                            contentDescription = "Angepinnt",
                                            tint = AmoledColors.Amber,
                                            modifier = Modifier.size(13.dp)
                                        )
                                    } else if (isActive) {
                                        Box(
                                            modifier = Modifier
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(AmoledColors.Cyan)
                                        )
                                    }
                                    Text(
                                        session.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isActive) AmoledColors.TextPrimary else AmoledColors.TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        formatSessionTimestamp(session.updatedAtMs),
                                        fontSize = 10.5.sp,
                                        color = AmoledColors.TextMuted
                                    )
                                }

                                if (session.preview.isNotBlank()) {
                                    Text(
                                        session.preview,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = AmoledColors.TextMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        StatusBadge("${session.messageCount} Nachr.", if (isActive) AmoledColors.Cyan else AmoledColors.Indigo)
                                        if (session.modelHint.isNotBlank()) {
                                            Text(
                                                session.modelHint.substringAfter('/').take(16),
                                                fontSize = 10.sp,
                                                color = AmoledColors.TextMuted,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(0.dp)) {
                                        IconButton(
                                            onClick = { onTogglePinSession(session.id) },
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.PushPin,
                                                contentDescription = "Anpinnen",
                                                tint = if (session.pinned) AmoledColors.Amber else AmoledColors.TextMuted,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                        IconButton(
                                            onClick = {
                                                renameTarget = session
                                                renameInput = session.title
                                            },
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.Edit,
                                                contentDescription = "Umbenennen",
                                                tint = AmoledColors.TextMuted,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                        IconButton(
                                            onClick = { deleteTarget = session },
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.DeleteOutline,
                                                contentDescription = "Löschen",
                                                tint = AmoledColors.Crimson.copy(alpha = 0.85f),
                                                modifier = Modifier.size(15.dp)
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

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = AmoledColors.SurfaceElevated,
            title = { Text("Chat umbenennen") },
            text = {
                OutlinedTextField(
                    value = renameInput,
                    onValueChange = { renameInput = it.take(60) },
                    singleLine = true,
                    label = { Text("Titel") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    onRenameSession(target.id, renameInput)
                    renameTarget = null
                }) { Text("Speichern") }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Abbrechen") }
            }
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            containerColor = AmoledColors.SurfaceElevated,
            title = { Text("Chat löschen?") },
            text = {
                Text(
                    "„${target.title}“ (${target.messageCount} Nachrichten) wird dauerhaft entfernt.",
                    color = AmoledColors.TextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteSession(target.id)
                        deleteTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AmoledColors.Crimson)
                ) { Text("Löschen") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Abbrechen") }
            }
        )
    }
}
