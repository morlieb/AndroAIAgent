package de.androaiagent.app.tools

import android.content.Context
import de.androaiagent.app.android.DeviceControlAdapter
import de.androaiagent.app.android.NotificationInboxStore
import de.androaiagent.app.android.SafFolderBridge
import de.androaiagent.app.core.agent.ToolParam
import de.androaiagent.app.core.agent.ToolRegistry
import de.androaiagent.app.core.agent.ToolResult
import de.androaiagent.app.core.agent.ToolSpec
import de.androaiagent.app.core.security.ActionTier
import de.androaiagent.app.core.security.PermissionLevel

/**
 * Registers Stage-1 opt-in Android adapter tools (14 tools across notifications, comms, device, and documents/SAF).
 * Because Progressive MCP folds categories by default, these add zero context bloat until needed.
 */
object StageOneTools {
    fun registerAll(
        context: Context,
        registry: ToolRegistry,
        device: DeviceControlAdapter,
        safUriProvider: () -> String,
        deviceControlAllowedProvider: () -> Boolean
    ) {
        // --- NOTIFICATIONS (strictly UNTRUSTED_DATA) ---
        registry.register(
            ToolSpec(
                name = "read_notifications",
                category = "notifications",
                permission = PermissionLevel.READ_ONLY,
                descriptionDe = "Liest die letzten Benachrichtigungen (optional Filter; immer UNTRUSTED_DATA).",
                descriptionEn = "Reads recent notifications (optional filter; always UNTRUSTED_DATA).",
                params = listOf(
                    ToolParam("query", "string", defaultValue = "", maxLength = 80),
                    ToolParam("limit", "integer", defaultValue = 10, minInt = 1, maxInt = 25)
                ),
                keywordsDe = listOf("benachrichtigung", "benachrichtigungen", "nachricht", "nachrichten", "verpasst"),
                keywordsEn = listOf("notification", "notifications", "messages", "missed"),
                handler = { args, lang ->
                    if (!NotificationInboxStore.isListenerEnabled(context)) {
                        ToolResult(
                            false,
                            if (lang == "en") "Notification access not enabled. Open System → HyperOS Setup → Notification Access."
                            else "Benachrichtigungszugriff ist deaktiviert. Aktiviere ihn unter System → HyperOS-Hilfe → Benachrichtigungszugriff."
                        )
                    } else {
                        val list = NotificationInboxStore.recent(
                            limit = (args["limit"] as? Int) ?: 10,
                            filterQuery = (args["query"] as? String).orEmpty()
                        )
                        if (list.isEmpty()) {
                            ToolResult(true, if (lang == "en") "No matching notifications captured yet." else "Keine passenden Benachrichtigungen im Zwischenspeicher.")
                        } else {
                            val txt = list.joinToString("\n") {
                                "[${it.formattedTime()}] ${it.appLabel} · ${it.title}: ${it.text}"
                            }
                            ToolResult(true, txt, tainted = true)
                        }
                    }
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "clear_notifications_cache",
                category = "notifications",
                permission = PermissionLevel.CONFIRM_REQUIRED,
                actionTier = ActionTier.LOCAL_DATA,
                descriptionDe = "Leert den lokalen Benachrichtigungs-Zwischenspeicher.",
                descriptionEn = "Clears the local notification ring buffer.",
                params = emptyList(),
                keywordsDe = listOf("benachrichtigung", "leeren", "löschen"),
                keywordsEn = listOf("notifications", "clear", "cache"),
                handler = { _, lang ->
                    NotificationInboxStore.clear()
                    ToolResult(true, if (lang == "en") "Notification cache cleared." else "Benachrichtigungs-Cache geleert.")
                }
            )
        )

        // --- COMMS (Read contacts + safe prefilled Intent drafts only, NEVER silent send) ---
        registry.register(
            ToolSpec(
                name = "lookup_contact",
                category = "comms",
                permission = PermissionLevel.READ_ONLY,
                descriptionDe = "Sucht Telefonnummer/E-Mail eines Kontakts.",
                descriptionEn = "Looks up a contact's phone number or email.",
                params = listOf(ToolParam("query", "string", required = true, maxLength = 80)),
                keywordsDe = listOf("kontakt", "telefonnummer", "nummer", "email", "adresse"),
                keywordsEn = listOf("contact", "phone", "number", "email"),
                handler = { args, lang ->
                    val (ok, hits) = device.lookupContacts((args["query"] as? String).orEmpty())
                    if (!ok) {
                        ToolResult(false, if (lang == "en") "READ_CONTACTS permission missing." else "Berechtigung 'Kontakte lesen' fehlt.")
                    } else if (hits.isEmpty()) {
                        ToolResult(true, if (lang == "en") "No matching contact found." else "Kein passender Kontakt gefunden.")
                    } else {
                        val txt = hits.joinToString("\n") { h ->
                            "${h.name} | tel=${h.phone.ifBlank { "-" }} | mail=${h.email.ifBlank { "-" }}"
                        }
                        ToolResult(true, txt, tainted = true)
                    }
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "prepare_sms",
                category = "comms",
                permission = PermissionLevel.CONFIRM_REQUIRED,
                sensitive = true,
                actionTier = ActionTier.SENSITIVE_EXTERNAL,
                descriptionDe = "Öffnet einen SMS-Entwurf (kein stilles Senden!).",
                descriptionEn = "Opens a prefilled SMS draft (never sends silently!).",
                params = listOf(
                    ToolParam("phone", "string", required = true, maxLength = 32),
                    ToolParam("text", "string", required = true, maxLength = 600)
                ),
                keywordsDe = listOf("sms", "nachricht", "text"),
                keywordsEn = listOf("sms", "text", "draft"),
                handler = { args, _ ->
                    val (ok, msg) = device.draftSms((args["phone"] as? String).orEmpty(), (args["text"] as? String).orEmpty())
                    ToolResult(ok, msg)
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "prepare_email",
                category = "comms",
                permission = PermissionLevel.CONFIRM_REQUIRED,
                sensitive = true,
                actionTier = ActionTier.SENSITIVE_EXTERNAL,
                descriptionDe = "Öffnet einen E-Mail-Entwurf (kein stilles Senden!).",
                descriptionEn = "Opens a prefilled email draft (never sends silently!).",
                params = listOf(
                    ToolParam("to", "string", required = true, maxLength = 120),
                    ToolParam("subject", "string", required = true, maxLength = 150),
                    ToolParam("body", "string", required = true, maxLength = 1500)
                ),
                keywordsDe = listOf("email", "mail", "entwurf"),
                keywordsEn = listOf("email", "mail", "draft"),
                handler = { args, _ ->
                    val (ok, msg) = device.draftEmail(
                        (args["to"] as? String).orEmpty(),
                        (args["subject"] as? String).orEmpty(),
                        (args["body"] as? String).orEmpty()
                    )
                    ToolResult(ok, msg)
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "prepare_call",
                category = "comms",
                permission = PermissionLevel.CONFIRM_REQUIRED,
                sensitive = true,
                actionTier = ActionTier.SENSITIVE_EXTERNAL,
                descriptionDe = "Öffnet die Wähltastatur mit Nummer (kein automatischer Anruf).",
                descriptionEn = "Opens dialer with prefilled number (never auto-calls).",
                params = listOf(ToolParam("phone", "string", required = true, maxLength = 32)),
                keywordsDe = listOf("anrufen", "anruf", "telefon"),
                keywordsEn = listOf("call", "dial", "phone"),
                handler = { args, _ ->
                    val (ok, msg) = device.draftCall((args["phone"] as? String).orEmpty())
                    ToolResult(ok, msg)
                }
            )
        )

        // --- DEVICE CONTROL (gentle, non-root, non-Accessibility) ---
        registry.register(
            ToolSpec(
                name = "set_dnd",
                category = "device",
                permission = PermissionLevel.CONFIRM_REQUIRED,
                sensitive = true,
                actionTier = ActionTier.SENSITIVE_EXTERNAL,
                descriptionDe = "Aktiviert oder deaktiviert 'Nicht stören' (DND).",
                descriptionEn = "Turns Do Not Disturb (DND) on or off.",
                params = listOf(ToolParam("enabled", "boolean", required = true)),
                keywordsDe = listOf("nicht stören", "dnd", "ruhe", "stumm"),
                keywordsEn = listOf("dnd", "do not disturb", "silent"),
                handler = { args, _ ->
                    if (!deviceControlAllowedProvider()) ToolResult(false, "Gerätesteuerung ist in den Einstellungen deaktiviert.")
                    else {
                        val (ok, msg) = device.setDnd((args["enabled"] as? Boolean) ?: true)
                        ToolResult(ok, msg)
                    }
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "set_volume",
                category = "device",
                permission = PermissionLevel.CONFIRM_REQUIRED,
                actionTier = ActionTier.DEVICE_SYSTEM,
                descriptionDe = "Setzt Lautstärke (media, ring, alarm, notification) in %.",
                descriptionEn = "Sets stream volume (media, ring, alarm, notification) in %.",
                params = listOf(
                    ToolParam("stream", "string", defaultValue = "media", enumValues = listOf("media", "ring", "alarm", "notification")),
                    ToolParam("percent", "integer", required = true, minInt = 0, maxInt = 100)
                ),
                keywordsDe = listOf("lautstärke", "leiser", "lauter", "stumm", "ton"),
                keywordsEn = listOf("volume", "louder", "quieter", "mute"),
                handler = { args, _ ->
                    if (!deviceControlAllowedProvider()) ToolResult(false, "Gerätesteuerung ist in den Einstellungen deaktiviert.")
                    else {
                        val (ok, msg, _) = device.setVolume(
                            (args["stream"] as? String) ?: "media",
                            (args["percent"] as? Int) ?: 50
                        )
                        ToolResult(ok, msg)
                    }
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "set_flashlight",
                category = "device",
                permission = PermissionLevel.CONFIRM_REQUIRED,
                actionTier = ActionTier.DEVICE_SYSTEM,
                descriptionDe = "Schaltet die Taschenlampe ein oder aus (optional duration_seconds für Auto-Aus).",
                descriptionEn = "Turns flashlight / torch on or off (optional duration_seconds auto-off).",
                params = listOf(
                    ToolParam("enabled", "boolean", required = true),
                    ToolParam("duration_seconds", "integer", required = false, minInt = 1, maxInt = 300)
                ),
                keywordsDe = listOf("taschenlampe", "licht", "lampe", "blitz"),
                keywordsEn = listOf("flashlight", "torch", "light", "flash"),
                handler = { args, _ ->
                    if (!deviceControlAllowedProvider()) ToolResult(false, "Gerätesteuerung ist in den Einstellungen deaktiviert.")
                    else {
                        val enabled = (args["enabled"] as? Boolean) ?: true
                        val dur = (args["duration_seconds"] as? Number)?.toInt() ?: 0
                        val (ok, msg) = device.setTorch(enabled, dur)
                        ToolResult(ok, msg)
                    }
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "media_control",
                category = "device",
                permission = PermissionLevel.CONFIRM_REQUIRED,
                actionTier = ActionTier.DEVICE_SYSTEM,
                descriptionDe = "Steuert Medienwiedergabe (play_pause, play, pause, next, previous).",
                descriptionEn = "Controls media playback (play_pause, play, pause, next, previous).",
                params = listOf(
                    ToolParam("command", "string", required = true, enumValues = listOf("play_pause", "play", "pause", "next", "previous"))
                ),
                keywordsDe = listOf("musik", "medien", "pause", "weiter", "zurück", "song"),
                keywordsEn = listOf("music", "media", "pause", "play", "next", "previous"),
                handler = { args, _ ->
                    if (!deviceControlAllowedProvider()) ToolResult(false, "Gerätesteuerung ist in den Einstellungen deaktiviert.")
                    else {
                        val cmd = (args["command"] as? String) ?: (args["action"] as? String) ?: "play_pause"
                        val (ok, msg) = device.mediaControl(cmd)
                        ToolResult(ok, msg)
                    }
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "open_settings",
                category = "device",
                permission = PermissionLevel.CONFIRM_REQUIRED,
                actionTier = ActionTier.DEVICE_SYSTEM,
                descriptionDe = "Öffnet eine erlaubte Android-/HyperOS-Einstellungsseite.",
                descriptionEn = "Opens a whitelisted Android/HyperOS settings panel.",
                params = listOf(
                    ToolParam(
                        "target", "string", required = true,
                        enumValues = listOf("wifi", "bluetooth", "dnd", "notifications", "notification_listener", "battery", "app_info", "hyperos_autostart")
                    )
                ),
                keywordsDe = listOf("einstellungen", "settings", "wlan", "bluetooth", "autostart", "akku"),
                keywordsEn = listOf("settings", "wifi", "bluetooth", "battery", "autostart"),
                handler = { args, _ ->
                    val (ok, msg) = device.openWhitelistedSettings((args["target"] as? String).orEmpty())
                    ToolResult(ok, msg)
                }
            )
        )

        // --- SAF FOLDER BRIDGE (added into 'documents' category) ---
        registry.register(
            ToolSpec(
                name = "list_saf_files",
                category = "documents",
                permission = PermissionLevel.READ_ONLY,
                descriptionDe = "Listet Dateien im verbundenen SAF-Ordner (z.B. Obsidian/Downloads).",
                descriptionEn = "Lists files in the connected SAF folder.",
                params = listOf(ToolParam("query", "string", defaultValue = "", maxLength = 80)),
                keywordsDe = listOf("ordner", "saf", "obsidian", "dateien", "vault"),
                keywordsEn = listOf("folder", "saf", "obsidian", "files", "vault"),
                handler = { args, _ ->
                    val uri = safUriProvider()
                    if (uri.isBlank()) ToolResult(false, "Kein SAF-Ordner verbunden (Docs → Ordner verbinden).")
                    else {
                        val entries = SafFolderBridge.listFiles(context, uri, (args["query"] as? String).orEmpty(), 25)
                        if (entries.isEmpty()) ToolResult(true, "Keine passenden Dateien im SAF-Ordner.")
                        else ToolResult(true, entries.joinToString("\n") { "${if (it.isDir) "[DIR]" else "[FILE]"} ${it.name}" })
                    }
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "read_saf_file",
                category = "documents",
                permission = PermissionLevel.READ_ONLY,
                descriptionDe = "Liest eine Text-/Markdown-Datei aus dem SAF-Ordner (UNTRUSTED_DATA).",
                descriptionEn = "Reads a text/markdown file from the SAF folder (UNTRUSTED_DATA).",
                params = listOf(ToolParam("filename", "string", required = true, maxLength = 100)),
                keywordsDe = listOf("datei", "lesen", "markdown", "saf"),
                keywordsEn = listOf("file", "read", "markdown", "saf"),
                handler = { args, _ ->
                    val (ok, txt) = SafFolderBridge.readTextFile(context, safUriProvider(), (args["filename"] as? String).orEmpty())
                    ToolResult(ok, txt, tainted = ok)
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "write_saf_note",
                category = "documents",
                permission = PermissionLevel.CONFIRM_REQUIRED,
                actionTier = ActionTier.LOCAL_DATA,
                descriptionDe = "Speichert eine .md/.txt-Notiz im verbundenen SAF-Ordner.",
                descriptionEn = "Writes a .md/.txt note into the connected SAF folder.",
                params = listOf(
                    ToolParam("filename", "string", required = true, maxLength = 100),
                    ToolParam("content", "string", required = true, maxLength = 4000)
                ),
                keywordsDe = listOf("saf", "speichern", "markdown", "exportieren", "obsidian"),
                keywordsEn = listOf("saf", "write", "markdown", "obsidian"),
                handler = { args, _ ->
                    val (ok, msg) = SafFolderBridge.writeNoteFile(
                        context, safUriProvider(),
                        (args["filename"] as? String).orEmpty(),
                        (args["content"] as? String).orEmpty()
                    )
                    ToolResult(ok, msg)
                }
            )
        )
    }
}
