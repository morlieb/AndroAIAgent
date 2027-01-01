package de.androaiagent.app.tools

import android.content.Context
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import de.androaiagent.app.android.AgentAccessibilityService
import de.androaiagent.app.android.ScreenCaptureManager
import de.androaiagent.app.core.agent.ToolParam
import de.androaiagent.app.core.agent.ToolRegistry
import de.androaiagent.app.core.agent.ToolResult
import de.androaiagent.app.core.agent.ToolSpec
import de.androaiagent.app.core.config.AgentSettings
import de.androaiagent.app.core.config.EngineMode
import de.androaiagent.app.core.network.OpenAiCompatClient
import de.androaiagent.app.core.screen.ScreenSafety
import de.androaiagent.app.core.security.ActionTier
import de.androaiagent.app.core.security.PermissionLevel
import kotlinx.coroutines.runBlocking
import java.util.Base64

/**
 * Agent screen control (category `screen`, HIGH_RISK):
 *  - `screen_see`: Accessibility UI-tree snapshot (what is on screen, semantically).
 *  - `screen_screenshot`: MediaProjection frame; described by a vision-capable
 *    external model when available, otherwise metadata only.
 *  - Actions (tap / type / swipe / back / home / open app) require the opt-in
 *    AccessibilityService + deviceControlAllowed + PolicyEngine confirmation,
 *    and are hard-blocked while a sensitive app (banking, passwords, …) is in
 *    the foreground.
 */
object ScreenTools {
    fun registerAll(
        context: Context,
        registry: ToolRegistry,
        capture: ScreenCaptureManager,
        settingsProvider: () -> AgentSettings,
        openAiClientProvider: () -> OpenAiCompatClient,
        chatPoster: (text: String, imagePath: String) -> Unit = { _, _ -> }
    ) {
        fun gated(lang: String): ToolResult? =
            if (settingsProvider().deviceControlAllowed) null else ToolResult(
                false,
                if (lang == "en") "Device control is disabled in settings. Enable it first."
                else "Gerätesteuerung ist in den Einstellungen deaktiviert."
            )

        fun serviceEnabled(lang: String): ToolResult? =
            if (AgentAccessibilityService.isEnabled(context)) null else ToolResult(
                false,
                if (lang == "en") "AccessibilityService is not enabled. In the AndroAIAgent app: bottom tab System (first section, top card 'Bildschirmsteuerung (opt-in)') → '1. Accessibility-Zugriff aktivieren', then enable AndroAIAgent in Android Settings."
                else "Accessibility-Service ist nicht aktiviert. In der AndroAIAgent-App: Tab System (erste Sektion, oberste Karte 'Bildschirmsteuerung (opt-in)') → '1. Accessibility-Zugriff aktivieren' → AndroAIAgent in den Android-Einstellungen einschalten."
            )

        registry.register(ToolSpec(
            name = "screen_see", category = "screen",
            permission = PermissionLevel.READ_ONLY, actionTier = ActionTier.READ_ONLY,
            isStateObservation = true,
            descriptionDe = "Liest die aktuelle Bildschirm-Oberfläche (UI-Baum: App, Buttons, Texte, Positionen).",
            descriptionEn = "Reads the current screen UI tree (app, buttons, texts, positions).",
            params = emptyList(),
            keywordsDe = listOf("bildschirm", "sehen", "screen", "oberfläche", "was ist", "aktuell"),
            keywordsEn = listOf("screen", "see", "ui", "current", "what is"),
            handler = { _, lang ->
                serviceEnabled(lang)?.let { return@ToolSpec it }
                val snap = AgentAccessibilityService.snapshot()
                    ?: return@ToolSpec ToolResult(false, if (lang == "en") "Accessibility enabled but service not bound yet — wait a moment and retry." else "Accessibility ist aktiviert, aber der Dienst ist noch nicht verbunden — bitte kurz warten und erneut versuchen.")
                if (ScreenSafety.isSensitivePackage(snap.packageName)) {
                    return@ToolSpec ToolResult(false, "Sensible App im Vordergrund (${snap.packageName}) — Lesen gesperrt.")
                }
                val formatted = ScreenSafety.formatSnapshot(snap)
                if (snap.nodes.isEmpty() && snap.packageName.isNotBlank() &&
                    snap.packageName !in setOf("android", "com.android.systemui", "com.miui.home")
                ) {
                    // Canvas/OpenGL apps (games) have no Accessibility tree — this is
                    // normal rendering, not an anti-cheat block. Say so explicitly.
                    return@ToolSpec ToolResult(
                        true,
                        "$formatted\nHinweis: 0 UI-Elemente in '${snap.packageName}' — Canvas/OpenGL-App (z. B. Spiel): kein Accessibility-Baum vorhanden, kein Anti-Cheat-Hinweis. Sicht nur per screen_screenshot (Vision) oder Koordinaten-Taps (screen_tap mit x/y)."
                    )
                }
                ToolResult(true, formatted)
            }
        ))

        registry.register(ToolSpec(
            name = "screen_send_screenshot", category = "screen",
            permission = PermissionLevel.READ_ONLY, actionTier = ActionTier.READ_ONLY,
            isStateObservation = true,
            descriptionDe = "Macht einen Screenshot und leitet ihn als Bild direkt in den Chat an den Nutzer weiter (mit Vision-Beschreibung, falls verfügbar).",
            descriptionEn = "Takes a screenshot and forwards it as an image directly into the chat (with a vision description when available).",
            params = emptyList(),
            keywordsDe = listOf("screenshot senden", "bild senden", "zeig mir", "zeige"),
            keywordsEn = listOf("send screenshot", "show me", "forward screenshot"),
            handler = { _, lang ->
                if (!capture.isActive) {
                    return@ToolSpec ToolResult(
                        false,
                        if (lang == "en") "No screen-capture session. Grant it first: bottom tab System (first section, top card) → '2. Bildschirmaufnahme erlauben'."
                        else "Keine Bildschirmaufnahme-Sitzung. Bitte zuerst erteilen: Tab System (erste Sektion, oberste Karte) → '2. Bildschirmaufnahme erlauben'."
                    )
                }
                val jpeg = capture.captureJpeg()
                    ?: return@ToolSpec ToolResult(false, if (lang == "en") "Screenshot failed." else "Screenshot fehlgeschlagen.")
                val dir = java.io.File(context.filesDir, "screenshots").apply { mkdirs() }
                val file = java.io.File(dir, "agent-${System.currentTimeMillis()}.jpg")
                java.io.FileOutputStream(file).use { it.write(jpeg) }
                val cfg = settingsProvider()
                val description = if (cfg.engineMode == EngineMode.EXTERNAL_OPENAI_API) {
                    val b64 = Base64.getEncoder().encodeToString(jpeg)
                    val prompt = if (lang == "en") "Describe what is on this Android screen concisely."
                    else "Beschreibe, was auf diesem Android-Bildschirm zu sehen ist, kurz und präzise."
                    runCatching {
                        runBlocking {
                            val client = openAiClientProvider()
                            client.analyzeImageBase64(b64, prompt, cfg.modelOverride.ifBlank { null }).content
                        }
                    }.getOrNull()?.takeIf { it.isNotBlank() }
                } else null
                chatPoster(
                    if (description != null) "📷 Screenshot:\n$description" else "📷 Screenshot aufgenommen.",
                    file.absolutePath
                )
                ToolResult(true, if (lang == "en") "Screenshot forwarded into the chat." else "Screenshot wurde in den Chat weitergeleitet.")
            }
        ))

        registry.register(ToolSpec(
            name = "screen_capture_status", category = "screen",
            permission = PermissionLevel.READ_ONLY, actionTier = ActionTier.READ_ONLY,
            descriptionDe = "Zeigt Zustand der Bildschirmaufnahme (Sitzung aktiv/abgelaufen/nie erteilt) und Accessibility-Aktivierung.",
            descriptionEn = "Shows screen-capture session state (active/expired/never granted) and Accessibility activation.",
            params = emptyList(),
            keywordsDe = listOf("bildschirmaufnahme", "sitzung", "status", "berechtigung"),
            keywordsEn = listOf("capture", "session", "status", "permission"),
            handler = { _, lang ->
                val a11y = AgentAccessibilityService.isEnabled(context)
                val state = when {
                    capture.isActive -> if (lang == "en") "ACTIVE" else "AKTIV"
                    capture.wasGranted -> if (lang == "en") "EXPIRED (app was stopped/killed — grant again)" else "ABGELAUFEN (App wurde beendet/gestoppt — bitte erneut erteilen)"
                    else -> if (lang == "en") "NEVER GRANTED" else "NICHT ERTEILT"
                }
                ToolResult(
                    true,
                    "Bildschirmaufnahme: $state · Accessibility: ${if (a11y) "aktiviert" else "nicht aktiviert"} · Gerätesteuerung: ${if (settingsProvider().deviceControlAllowed) "an" else "aus"}"
                )
            }
        ))

        registry.register(ToolSpec(
            name = "screen_screenshot", category = "screen",
            permission = PermissionLevel.READ_ONLY, actionTier = ActionTier.READ_ONLY,
            isStateObservation = true,
            descriptionDe = "Macht einen Screenshot. Mit externem Vision-Modell wird er beschrieben; lokal nur Metadaten.",
            descriptionEn = "Takes a screenshot. With an external vision model it is described; locally only metadata.",
            params = emptyList(),
            keywordsDe = listOf("screenshot", "bildschirmfoto", "aufnahme", "foto vom bildschirm"),
            keywordsEn = listOf("screenshot", "capture", "screen photo"),
            handler = { _, lang ->
                if (!capture.isActive) {
                    val expired = capture.wasGranted
                    return@ToolSpec ToolResult(
                        false,
                        if (expired) {
                            if (lang == "en") "Screen-capture session expired (app was stopped/killed). Grant it again: bottom tab System (first section, top card 'Bildschirmsteuerung (opt-in)') → '2. Bildschirmaufnahme erlauben' and confirm the system prompt."
                            else "Bildschirmaufnahme-Sitzung abgelaufen (App wurde beendet/gestoppt). Bitte erneut erteilen: Tab System (erste Sektion, oberste Karte 'Bildschirmsteuerung (opt-in)') → '2. Bildschirmaufnahme erlauben' und die System-Abfrage bestätigen."
                        } else {
                            if (lang == "en") "No screen-capture session yet. Grant it first: bottom tab System (first section, top card 'Bildschirmsteuerung (opt-in)') → '2. Bildschirmaufnahme erlauben' and confirm the system prompt."
                            else "Noch keine Bildschirmaufnahme-Sitzung. Bitte zuerst erteilen: Tab System (erste Sektion, oberste Karte 'Bildschirmsteuerung (opt-in)') → '2. Bildschirmaufnahme erlauben' und die System-Abfrage bestätigen."
                        }
                    )
                }
                val jpeg = capture.captureJpeg()
                    ?: return@ToolSpec ToolResult(false, if (lang == "en") "Screenshot failed (no frame available)." else "Screenshot fehlgeschlagen (kein Frame verfügbar).")
                val cfg = settingsProvider()
                if (cfg.engineMode == EngineMode.EXTERNAL_OPENAI_API) {
                    val b64 = Base64.getEncoder().encodeToString(jpeg)
                    val prompt = if (lang == "en") "Describe what is on this Android screen: visible app, texts, buttons, and what the user can do next. Be concise."
                    else "Beschreibe, was auf diesem Android-Bildschirm zu sehen ist: sichtbare App, Texte, Buttons und was der Nutzer als Nächstes tun kann. Kurz und präzise."
                    // The configured chat model may be text-only (vision 400/empty) — try
                    // the override first, then other models from the server list.
                    val candidates = linkedSetOf<String>().apply {
                        if (cfg.modelOverride.isNotBlank()) add(cfg.modelOverride)
                        runCatching { runBlocking { openAiClientProvider().listModels() } }.getOrNull()?.forEach { if (it.isNotBlank()) add(it) }
                    }.take(3).toList().ifEmpty { listOf("") }
                    var lastError: String? = null
                    for (candidate in candidates) {
                        val result = runCatching {
                            runBlocking { openAiClientProvider().analyzeImageBase64(b64, prompt, candidate) }
                        }.getOrElse { lastError = "${it::class.simpleName}: ${it.message}"; null }
                        if (result != null && result.content.isNotBlank()) {
                            return@ToolSpec ToolResult(true, result.content)
                        }
                        if (result != null) lastError = "Modell '$candidate' lieferte leere Antwort (kein Vision-Support?)"
                    }
                    val file = capture.saveLastCapture()
                    return@ToolSpec ToolResult(
                        false,
                        "Vision-Modell konnte den Screenshot nicht beschreiben (Modelle versucht: ${candidates.joinToString()}). Letzter Fehler: ${lastError ?: "unbekannt"}. Screenshot gespeichert: ${file?.absolutePath ?: "nein"}. Prüfe, ob das aktive Modell Bilder unterstützt (z. B. ein Vision-Modell in den Einstellungen wählen)."
                    )
                }
                val file = capture.saveLastCapture()
                ToolResult(true, if (lang == "en") "Screenshot captured (${jpeg.size} bytes JPEG)${file?.let { ", saved to ${it.absolutePath}" } ?: ""}. Vision description requires an external API model; use screen_see for the UI tree instead."
                    else "Screenshot aufgenommen (${jpeg.size} Bytes JPEG)${file?.let { ", gespeichert unter ${it.absolutePath}" } ?: ""}. Beschreibung per Vision-Modell erfordert externes API-Modell — für Bedienung screen_see nutzen.")
            }
        ))

        registry.register(ToolSpec(
            name = "screen_tap", category = "screen",
            permission = PermissionLevel.CONFIRM_REQUIRED, actionTier = ActionTier.DEVICE_SYSTEM,
            descriptionDe = "Tippt auf ein Element (per Text/ID) oder auf Koordinaten (x, y).",
            descriptionEn = "Taps an element (by text/id) or coordinates (x, y).",
            params = listOf(
                ToolParam("query", "string", defaultValue = "", maxLength = 80),
                ToolParam("x", "integer", defaultValue = -1, minInt = -1, maxInt = 5000),
                ToolParam("y", "integer", defaultValue = -1, minInt = -1, maxInt = 5000)
            ),
            keywordsDe = listOf("tippe", "klicke", "drücke", "tap", "öffne"),
            keywordsEn = listOf("tap", "click", "press"),
            handler = { args, lang ->
                gated(lang)?.let { return@ToolSpec it }
                serviceEnabled(lang)?.let { return@ToolSpec it }
                val query = (args["query"] as? String).orEmpty()
                val x = (args["x"] as? Int) ?: -1
                val y = (args["y"] as? Int) ?: -1
                if (query.isNotBlank()) {
                    val (ok, msg) = AgentAccessibilityService.tapByText(query)
                    ToolResult(ok, msg)
                } else if (x >= 0 && y >= 0) {
                    val (ok, msg) = AgentAccessibilityService.tapAt(x, y)
                    ToolResult(ok, msg)
                } else {
                    ToolResult(false, if (lang == "en") "Provide query or x+y." else "Bitte query oder x+y angeben.")
                }
            }
        ))

        registry.register(ToolSpec(
            name = "screen_type", category = "screen",
            permission = PermissionLevel.CONFIRM_REQUIRED, actionTier = ActionTier.DEVICE_SYSTEM,
            descriptionDe = "Gibt Text in das fokussierte Eingabefeld ein.",
            descriptionEn = "Types text into the focused input field.",
            params = listOf(ToolParam("text", "string", required = true, maxLength = 1000)),
            keywordsDe = listOf("eingeben", "tippe text", "schreibe", "texteingabe"),
            keywordsEn = listOf("type", "enter text", "input"),
            handler = { args, lang ->
                gated(lang)?.let { return@ToolSpec it }
                serviceEnabled(lang)?.let { return@ToolSpec it }
                val text = (args["text"] as? String).orEmpty()
                if (text.isBlank()) return@ToolSpec ToolResult(false, if (lang == "en") "text required." else "Text erforderlich.")
                val (ok, msg) = AgentAccessibilityService.typeText(text)
                ToolResult(ok, msg)
            }
        ))

        registry.register(ToolSpec(
            name = "screen_swipe", category = "screen",
            permission = PermissionLevel.CONFIRM_REQUIRED, actionTier = ActionTier.DEVICE_SYSTEM,
            descriptionDe = "Führt eine Wischgeste von (x1,y1) nach (x2,y2) aus (z. B. scrollen).",
            descriptionEn = "Performs a swipe gesture from (x1,y1) to (x2,y2) (e.g. scroll).",
            params = listOf(
                ToolParam("x1", "integer", required = true, minInt = 0, maxInt = 5000),
                ToolParam("y1", "integer", required = true, minInt = 0, maxInt = 5000),
                ToolParam("x2", "integer", required = true, minInt = 0, maxInt = 5000),
                ToolParam("y2", "integer", required = true, minInt = 0, maxInt = 5000)
            ),
            keywordsDe = listOf("wischen", "swipe", "scrollen", "nach unten", "nach oben"),
            keywordsEn = listOf("swipe", "scroll", "drag"),
            handler = { args, lang ->
                gated(lang)?.let { return@ToolSpec it }
                serviceEnabled(lang)?.let { return@ToolSpec it }
                val (ok, msg) = AgentAccessibilityService.swipe(
                    (args["x1"] as? Int) ?: 0, (args["y1"] as? Int) ?: 0,
                    (args["x2"] as? Int) ?: 0, (args["y2"] as? Int) ?: 0
                )
                ToolResult(ok, msg)
            }
        ))

        registry.register(ToolSpec(
            name = "screen_back", category = "screen",
            permission = PermissionLevel.CONFIRM_REQUIRED, actionTier = ActionTier.DEVICE_SYSTEM,
            descriptionDe = "Drückt die Android-Zurück-Taste.",
            descriptionEn = "Presses the Android Back button.",
            params = emptyList(),
            keywordsDe = listOf("zurück", "back", "vorherige"),
            keywordsEn = listOf("back", "previous"),
            handler = { _, lang ->
                gated(lang)?.let { return@ToolSpec it }
                serviceEnabled(lang)?.let { return@ToolSpec it }
                val (ok, msg) = AgentAccessibilityService.globalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
                ToolResult(ok, msg)
            }
        ))

        registry.register(ToolSpec(
            name = "screen_home", category = "screen",
            permission = PermissionLevel.CONFIRM_REQUIRED, actionTier = ActionTier.DEVICE_SYSTEM,
            descriptionDe = "Geht zum Android-Homescreen.",
            descriptionEn = "Goes to the Android home screen.",
            params = emptyList(),
            keywordsDe = listOf("homescreen", "startbildschirm", "home"),
            keywordsEn = listOf("home", "homescreen"),
            handler = { _, lang ->
                gated(lang)?.let { return@ToolSpec it }
                serviceEnabled(lang)?.let { return@ToolSpec it }
                val (ok, msg) = AgentAccessibilityService.globalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME)
                ToolResult(ok, msg)
            }
        ))

        registry.register(ToolSpec(
            name = "screen_open_app", category = "screen",
            permission = PermissionLevel.CONFIRM_REQUIRED, actionTier = ActionTier.DEVICE_SYSTEM,
            descriptionDe = "Öffnet eine App per Paketname oder Anzeigename.",
            descriptionEn = "Opens an app by package name or display name.",
            params = listOf(ToolParam("package", "string", required = true, maxLength = 120)),
            keywordsDe = listOf("app öffnen", "starte app", "öffne", "start"),
            keywordsEn = listOf("open app", "launch", "start app"),
            handler = { args, lang ->
                gated(lang)?.let { return@ToolSpec it }
                val query = (args["package"] as? String).orEmpty()
                if (query.isBlank()) return@ToolSpec ToolResult(false, if (lang == "en") "package required." else "Paketname erforderlich.")
                if (ScreenSafety.isSensitivePackage(query)) {
                    return@ToolSpec ToolResult(false, if (lang == "en") "Opening sensitive apps is blocked." else "Öffnen sensibler Apps ist gesperrt.")
                }
                val intent = context.packageManager.getLaunchIntentForPackage(query)
                    ?: context.packageManager.queryIntentActivities(
                        Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
                        android.content.pm.PackageManager.MATCH_ALL
                    ).firstOrNull { it.loadLabel(context.packageManager).toString().contains(query, ignoreCase = true) }
                        ?.let { Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setClassName(it.activityInfo.packageName, it.activityInfo.name) }
                if (intent == null) return@ToolSpec ToolResult(false, if (lang == "en") "No launchable app for '$query'." else "Keine startbare App für '$query' gefunden.")
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                return@ToolSpec runCatching {
                    context.startActivity(intent)
                    ToolResult(true, if (lang == "en") "Opening $query." else "Öffne $query.")
                }.getOrElse { ToolResult(false, "Start fehlgeschlagen: ${it.message}") }
            }
        ))
    }
}
