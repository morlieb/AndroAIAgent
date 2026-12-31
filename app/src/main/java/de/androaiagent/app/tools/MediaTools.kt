package de.androaiagent.app.tools

import de.androaiagent.app.android.MediaControllerAdapter
import de.androaiagent.app.core.agent.ToolParam
import de.androaiagent.app.core.agent.ToolRegistry
import de.androaiagent.app.core.agent.ToolResult
import de.androaiagent.app.core.agent.ToolSpec
import de.androaiagent.app.core.security.ActionTier
import de.androaiagent.app.core.security.PermissionLevel

/**
 * Registers comprehensive media playback & search tools in the 'media' MCP category:
 * active sessions inspection, seek/transport control, YouTube/YT Music, Spotify, and unified play.
 */
object MediaTools {
    fun registerAll(
        registry: ToolRegistry,
        media: MediaControllerAdapter,
        deviceControlAllowedProvider: () -> Boolean
    ) {
        registry.register(
            ToolSpec(
                name = "media_now_playing",
                category = "media",
                permission = PermissionLevel.READ_ONLY,
                descriptionDe = "Zeigt aktuell laufende Medien-Sessions (Titel, Artist, App, Status, Position).",
                descriptionEn = "Shows active media sessions (title, artist, app, state, position).",
                params = emptyList(),
                keywordsDe = listOf("läuft", "gerade", "song", "titel", "musik", "wiedergabe", "spotify", "youtube", "now"),
                keywordsEn = listOf("playing", "now", "track", "song", "music", "spotify", "youtube", "media"),
                handler = { _, lang ->
                    val (hasAccess, sessions) = media.getActiveSessions()
                    if (!hasAccess) {
                        ToolResult(
                            false,
                            if (lang == "en") "Active session inspection requires Notification Access (System → MCP & Tools → Notification Reader)."
                            else "Für 'Was läuft gerade' wird Benachrichtigungszugriff benötigt (System → MCP & Tools → Benachrichtigungen lesen)."
                        )
                    } else if (sessions.isEmpty()) {
                        ToolResult(
                            true,
                            if (lang == "en") "No active media session right now."
                            else "Aktuell keine aktive Medien-Wiedergabe."
                        )
                    } else {
                        val lines = sessions.map { s ->
                            val posSec = s.positionMs / 1000L
                            val durSec = s.durationMs / 1000L
                            val durPart = if (durSec > 0) " (${posSec}s/${durSec}s)" else ""
                            "- [${s.state}] ${s.appLabel}: ${s.title.ifBlank { "?" }}${if (s.artist.isNotBlank()) " — ${s.artist}" else ""}$durPart"
                        }
                        ToolResult(true, lines.joinToString("\n"), tainted = true)
                    }
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "media_control",
                category = "media",
                permission = PermissionLevel.CONFIRM_REQUIRED,
                actionTier = ActionTier.DEVICE_SYSTEM,
                descriptionDe = "Steuert Wiedergabe (play/pause/stop/next/previous/seek_forward_15s/seek_backward_15s/seek_to).",
                descriptionEn = "Controls playback (play/pause/stop/next/previous/seek_forward_15s/seek_backward_15s/seek_to).",
                params = listOf(
                    ToolParam(
                        "command", "string", required = true,
                        enumValues = listOf(
                            "play_pause", "play", "pause", "stop", "next", "previous",
                            "fast_forward", "rewind", "seek_forward_15s", "seek_backward_15s", "seek_to"
                        )
                    ),
                    ToolParam("position_seconds", "integer", required = false, minInt = 0, maxInt = 86400),
                    ToolParam("app_filter", "string", required = false, maxLength = 40)
                ),
                keywordsDe = listOf("musik", "medien", "pause", "weiter", "zurück", "song", "stopp", "vorspulen", "spulen"),
                keywordsEn = listOf("music", "media", "pause", "play", "next", "previous", "skip", "seek", "stop"),
                handler = { args, _ ->
                    if (!deviceControlAllowedProvider()) ToolResult(false, "Gerätesteuerung ist in den Einstellungen deaktiviert.")
                    else {
                        val cmd = (args["command"] as? String) ?: "play_pause"
                        val pos = (args["position_seconds"] as? Number)?.toInt()
                        val appFilter = (args["app_filter"] as? String).orEmpty()
                        val (ok, msg) = media.controlPlayback(cmd, pos, appFilter)
                        ToolResult(ok, msg)
                    }
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "media_search_youtube",
                category = "media",
                permission = PermissionLevel.CONFIRM_REQUIRED,
                actionTier = ActionTier.DEVICE_SYSTEM,
                descriptionDe = "Sucht oder startet Videos/Songs auf YouTube oder YouTube Music.",
                descriptionEn = "Searches or plays videos/songs on YouTube or YouTube Music.",
                params = listOf(
                    ToolParam("query", "string", required = true, maxLength = 160),
                    ToolParam("target", "string", required = false, enumValues = listOf("youtube", "youtube_music"), defaultValue = "youtube"),
                    ToolParam("autoplay", "boolean", required = false, defaultValue = false)
                ),
                keywordsDe = listOf("youtube", "video", "videos", "suche", "yt", "clip", "tutorial"),
                keywordsEn = listOf("youtube", "video", "videos", "search", "yt", "music", "watch"),
                handler = { args, _ ->
                    if (!deviceControlAllowedProvider()) ToolResult(false, "Gerätesteuerung ist in den Einstellungen deaktiviert.")
                    else {
                        val (ok, msg) = media.searchYouTube(
                            query = (args["query"] as? String).orEmpty(),
                            target = (args["target"] as? String) ?: "youtube",
                            autoplay = (args["autoplay"] as? Boolean) ?: false
                        )
                        ToolResult(ok, msg)
                    }
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "media_search_spotify",
                category = "media",
                permission = PermissionLevel.CONFIRM_REQUIRED,
                actionTier = ActionTier.DEVICE_SYSTEM,
                descriptionDe = "Sucht und spielt Songs, Künstler, Alben, Playlists oder Podcasts auf Spotify.",
                descriptionEn = "Searches and plays songs, artists, albums, playlists, or podcasts on Spotify.",
                params = listOf(
                    ToolParam("query", "string", required = true, maxLength = 160),
                    ToolParam(
                        "media_type", "string", required = false,
                        enumValues = listOf("any", "song", "artist", "album", "playlist", "podcast"),
                        defaultValue = "any"
                    ),
                    ToolParam("artist", "string", required = false, maxLength = 80),
                    ToolParam("autoplay", "boolean", required = false, defaultValue = true)
                ),
                keywordsDe = listOf("spotify", "song", "lied", "musik", "playlist", "album", "künstler", "podcast", "spiele"),
                keywordsEn = listOf("spotify", "song", "music", "playlist", "album", "artist", "podcast", "play"),
                handler = { args, _ ->
                    if (!deviceControlAllowedProvider()) ToolResult(false, "Gerätesteuerung ist in den Einstellungen deaktiviert.")
                    else {
                        val (ok, msg) = media.searchSpotify(
                            query = (args["query"] as? String).orEmpty(),
                            mediaType = (args["media_type"] as? String) ?: "any",
                            artist = (args["artist"] as? String).orEmpty(),
                            autoplay = (args["autoplay"] as? Boolean) ?: true
                        )
                        ToolResult(ok, msg)
                    }
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "media_play_anything",
                category = "media",
                permission = PermissionLevel.CONFIRM_REQUIRED,
                actionTier = ActionTier.DEVICE_SYSTEM,
                descriptionDe = "Spielt/sucht beliebige Medien oder Links (auto, spotify, youtube, youtube_music, podcast, local).",
                descriptionEn = "Plays or searches any media or link (auto, spotify, youtube, youtube_music, podcast, local).",
                params = listOf(
                    ToolParam("query", "string", required = true, maxLength = 240),
                    ToolParam(
                        "provider", "string", required = false,
                        enumValues = listOf("auto", "spotify", "youtube", "youtube_music", "podcast", "local"),
                        defaultValue = "auto"
                    ),
                    ToolParam("autoplay", "boolean", required = false, defaultValue = true)
                ),
                keywordsDe = listOf("spiel", "spiele", "abspielen", "podcast", "hören", "lied", "musik"),
                keywordsEn = listOf("play", "listen", "podcast", "audio", "stream"),
                handler = { args, _ ->
                    if (!deviceControlAllowedProvider()) ToolResult(false, "Gerätesteuerung ist in den Einstellungen deaktiviert.")
                    else {
                        val (ok, msg) = media.playAnything(
                            query = (args["query"] as? String).orEmpty(),
                            provider = (args["provider"] as? String) ?: "auto",
                            autoplay = (args["autoplay"] as? Boolean) ?: true
                        )
                        ToolResult(ok, msg)
                    }
                }
            )
        )
    }
}
