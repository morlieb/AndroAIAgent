package de.androaiagent.app.tools

import de.androaiagent.app.android.MediaControllerAdapter
import de.androaiagent.app.core.agent.ToolParam
import de.androaiagent.app.core.agent.ToolRegistry
import de.androaiagent.app.core.agent.ToolResult
import de.androaiagent.app.core.agent.ToolSpec
import de.androaiagent.app.core.security.ActionTier
import de.androaiagent.app.core.security.PermissionLevel
import de.androaiagent.app.core.spotify.SpotifyApiClient

/**
 * Registers comprehensive media playback, search & full Spotify Web API / Connect / Jam tools
 * in the 'media' MCP category (10 tools total).
 */
object MediaTools {
    fun registerAll(
        registry: ToolRegistry,
        media: MediaControllerAdapter,
        spotify: SpotifyApiClient,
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
                            if (lang == "en") "Active session inspection requires Notification Access (System → HyperOS Setup → Notification Access)."
                            else "Für 'Was läuft gerade' wird Benachrichtigungszugriff benötigt (System → HyperOS-Hilfe → Benachrichtigungszugriff)."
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
                descriptionDe = "Sucht und spielt Songs, Künstler, Alben, Playlists oder Podcasts direkt in der Spotify-App.",
                descriptionEn = "Searches and plays songs, artists, albums, playlists, or podcasts in the Spotify app.",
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

        // --- SPOTIFY WEB API: LIBRARY, CONNECT DEVICES, FULL PLAYER, PLAYLISTS & JAM ---

        registry.register(
            ToolSpec(
                name = "spotify_library",
                category = "media",
                permission = PermissionLevel.READ_ONLY,
                descriptionDe = "Liest deine Spotify-Playlists, Songs einer Playlist, Lieblingssongs, zuletzt gehörte/Top-Songs oder sucht mit URIs.",
                descriptionEn = "Reads your Spotify playlists, playlist tracks, liked songs, recently played/top tracks, or searches URIs.",
                params = listOf(
                    ToolParam(
                        "action", "string", required = true,
                        enumValues = listOf("playlists", "playlist_tracks", "liked_songs", "recently_played", "top_tracks", "top_artists", "search")
                    ),
                    ToolParam("query", "string", required = false, maxLength = 160),
                    ToolParam("playlist_id", "string", required = false, maxLength = 120),
                    ToolParam("media_type", "string", required = false, enumValues = listOf("track", "artist", "album", "playlist", "show", "any"), defaultValue = "track"),
                    ToolParam("time_range", "string", required = false, enumValues = listOf("short_term", "medium_term", "long_term"), defaultValue = "medium_term"),
                    ToolParam("limit", "integer", required = false, minInt = 1, maxInt = 50, defaultValue = 20),
                    ToolParam("offset", "integer", required = false, minInt = 0, maxInt = 1000, defaultValue = 0)
                ),
                keywordsDe = listOf("spotify", "playlist", "playlists", "songs", "lieder", "lieblingssongs", "liked", "zuletzt", "top", "bibliothek", "suche"),
                keywordsEn = listOf("spotify", "playlist", "playlists", "songs", "tracks", "liked", "recent", "top", "library", "search"),
                handler = { args, _ ->
                    val action = (args["action"] as? String).orEmpty().lowercase()
                    val limit = (args["limit"] as? Number)?.toInt() ?: 20
                    val offset = (args["offset"] as? Number)?.toInt() ?: 0
                    when (action) {
                        "playlists" -> {
                            val r = spotify.getMyPlaylists(limit, offset)
                            if (!r.ok) ToolResult(false, r.message)
                            else {
                                val list = r.data.orEmpty()
                                if (list.isEmpty()) ToolResult(true, "Keine Spotify-Playlists gefunden.")
                                else {
                                    val txt = list.joinToString("\n") { p ->
                                        "- ${p.name} (${p.trackCount} Tracks, Owner: ${p.owner.ifBlank { "-" }}) | id=${p.id} | uri=${p.uri}"
                                    }
                                    ToolResult(true, txt, tainted = true)
                                }
                            }
                        }
                        "playlist_tracks" -> {
                            val pid = (args["playlist_id"] as? String).orEmpty()
                            val r = spotify.getPlaylistTracks(pid, limit, offset)
                            if (!r.ok) ToolResult(false, r.message)
                            else formatTracksResult(r.data.orEmpty(), "Keine Tracks in dieser Playlist.")
                        }
                        "liked_songs" -> {
                            val r = spotify.getSavedTracks(limit, offset)
                            if (!r.ok) ToolResult(false, r.message)
                            else formatTracksResult(r.data.orEmpty(), "Keine gespeicherten Lieblingssongs gefunden.")
                        }
                        "recently_played" -> {
                            val r = spotify.getRecentlyPlayed(limit)
                            if (!r.ok) ToolResult(false, r.message)
                            else formatTracksResult(r.data.orEmpty(), "Keine kürzlich gehörten Songs gefunden.")
                        }
                        "top_tracks" -> {
                            val range = (args["time_range"] as? String) ?: "medium_term"
                            val r = spotify.getTopTracks(range, limit)
                            if (!r.ok) ToolResult(false, r.message)
                            else formatTracksResult(r.data.orEmpty(), "Keine Top-Songs gefunden.")
                        }
                        "top_artists" -> {
                            val range = (args["time_range"] as? String) ?: "medium_term"
                            val r = spotify.getTopArtists(range, limit)
                            if (!r.ok) ToolResult(false, r.message)
                            else {
                                val list = r.data.orEmpty()
                                if (list.isEmpty()) ToolResult(true, "Keine Top-Künstler gefunden.")
                                else ToolResult(true, list.joinToString("\n") { "- ${it.first} | uri=${it.second}" }, tainted = true)
                            }
                        }
                        "search" -> {
                            val q = (args["query"] as? String).orEmpty()
                            val mt = (args["media_type"] as? String) ?: "track"
                            val r = spotify.search(q, mt, limit.coerceAtMost(20))
                            if (!r.ok) ToolResult(false, r.message)
                            else ToolResult(true, r.data.orEmpty(), tainted = true)
                        }
                        else -> ToolResult(false, "Unbekannte spotify_library-Aktion: $action")
                    }
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "spotify_devices",
                category = "media",
                permission = PermissionLevel.READ_ONLY,
                descriptionDe = "Listet alle verfügbaren Spotify Connect Wiedergabegeräte und den aktuellen Spotify-Status.",
                descriptionEn = "Lists available Spotify Connect playback devices and current Spotify playback state.",
                params = emptyList(),
                keywordsDe = listOf("spotify", "gerät", "geräte", "wiedergabegerät", "lautsprecher", "connect", "device", "pc", "handy", "tv"),
                keywordsEn = listOf("spotify", "device", "devices", "speaker", "connect", "output", "playback"),
                handler = { _, _ ->
                    val devRes = spotify.getDevices()
                    if (!devRes.ok) return@ToolSpec ToolResult(false, devRes.message)
                    val devices = devRes.data.orEmpty()
                    val pbRes = spotify.getPlaybackState()
                    val sb = StringBuilder()
                    if (devices.isEmpty()) {
                        sb.append("Keine aktiven Spotify Connect-Geräte gefunden (Spotify auf dem Zielgerät kurz öffnen).")
                    } else {
                        sb.append("Verfügbare Spotify-Geräte:\n")
                        devices.forEach { d ->
                            val activeTag = if (d.isActive) " [AKTIV]" else ""
                            val vol = if (d.volumePercent >= 0) " | Lautstärke=${d.volumePercent}%" else ""
                            sb.append("- ${d.name} (${d.type})$activeTag$vol | id=${d.id}\n")
                        }
                    }
                    val pb = pbRes.data
                    if (pb != null) {
                        val tr = pb.track
                        sb.append("\nAktuelle Wiedergabe: ${if (pb.isPlaying) "PLAYING" else "PAUSED"}")
                        if (tr != null) sb.append(" · ${tr.name} — ${tr.artists}")
                        sb.append(" · Shuffle=${if (pb.shuffleState) "AN" else "AUS"} · Repeat=${pb.repeatState}")
                    }
                    ToolResult(true, sb.toString().trim(), tainted = true)
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "spotify_player",
                category = "media",
                permission = PermissionLevel.CONFIRM_REQUIRED,
                actionTier = ActionTier.DEVICE_SYSTEM,
                descriptionDe = "Steuert Spotify Connect: play (URI/Suche), pause, next, previous, seek, queue, transfer_device, shuffle, repeat, volume.",
                descriptionEn = "Controls Spotify Connect: play (URI/search), pause, next, previous, seek, queue, transfer_device, shuffle, repeat, volume.",
                params = listOf(
                    ToolParam(
                        "action", "string", required = true,
                        enumValues = listOf("play", "pause", "next", "previous", "seek", "queue", "transfer_device", "shuffle", "repeat", "volume")
                    ),
                    ToolParam("uri_or_query", "string", required = false, maxLength = 200),
                    ToolParam("device_id", "string", required = false, maxLength = 120),
                    ToolParam("device_name", "string", required = false, maxLength = 80),
                    ToolParam("position_seconds", "integer", required = false, minInt = 0, maxInt = 86400),
                    ToolParam("enabled", "boolean", required = false, defaultValue = true),
                    ToolParam("repeat_mode", "string", required = false, enumValues = listOf("off", "track", "context"), defaultValue = "off"),
                    ToolParam("volume_percent", "integer", required = false, minInt = 0, maxInt = 100)
                ),
                keywordsDe = listOf("spotify", "abspielen", "wiedergabegerät", "gerät", "wechseln", "warteschlange", "queue", "shuffle", "zufall", "repeat", "wiederholen", "lautstärke"),
                keywordsEn = listOf("spotify", "play", "device", "transfer", "queue", "shuffle", "repeat", "volume", "seek"),
                handler = { args, _ ->
                    if (!deviceControlAllowedProvider()) return@ToolSpec ToolResult(false, "Gerätesteuerung ist in den Einstellungen deaktiviert.")
                    val action = (args["action"] as? String).orEmpty().lowercase()
                    val resolvedDeviceId = resolveSpotifyDeviceId(
                        spotify = spotify,
                        explicitId = (args["device_id"] as? String).orEmpty(),
                        deviceName = (args["device_name"] as? String).orEmpty()
                    )
                    if (resolvedDeviceId.second != null) {
                        return@ToolSpec ToolResult(false, resolvedDeviceId.second!!)
                    }
                    val devId = resolvedDeviceId.first
                    val uriOrQuery = (args["uri_or_query"] as? String).orEmpty().trim()
                    val res = when (action) {
                        "play" -> {
                            val targetUri = resolvePlayableUri(spotify, uriOrQuery)
                            if (uriOrQuery.isNotBlank() && targetUri == null) {
                                return@ToolSpec ToolResult(false, "Kein passender Spotify-Treffer für '$uriOrQuery'.")
                            }
                            spotify.play(targetUri, devId)
                        }
                        "pause" -> spotify.pause(devId)
                        "next" -> spotify.next(devId)
                        "previous" -> spotify.previous(devId)
                        "seek" -> {
                            val pos = (args["position_seconds"] as? Number)?.toLong() ?: 0L
                            spotify.seek(pos * 1000L, devId)
                        }
                        "queue" -> {
                            val targetUri = resolvePlayableUri(spotify, uriOrQuery, tracksOnly = true)
                                ?: return@ToolSpec ToolResult(false, "Kein passender Song für Warteschlange gefunden: '$uriOrQuery'.")
                            spotify.addToQueue(targetUri, devId)
                        }
                        "transfer_device" -> {
                            if (devId.isNullOrBlank()) return@ToolSpec ToolResult(false, "Bitte device_id oder device_name angeben (vorher spotify_devices aufrufen).")
                            spotify.transferPlayback(devId, play = (args["enabled"] as? Boolean) ?: true)
                        }
                        "shuffle" -> spotify.setShuffle((args["enabled"] as? Boolean) ?: true, devId)
                        "repeat" -> spotify.setRepeat((args["repeat_mode"] as? String) ?: "off", devId)
                        "volume" -> {
                            val pct = (args["volume_percent"] as? Number)?.toInt() ?: 50
                            spotify.setVolume(pct, devId)
                        }
                        else -> return@ToolSpec ToolResult(false, "Unbekannte spotify_player-Aktion: $action")
                    }
                    ToolResult(res.ok, if (res.ok) (res.data ?: "OK") else res.message)
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "spotify_playlist_manage",
                category = "media",
                permission = PermissionLevel.CONFIRM_REQUIRED,
                actionTier = ActionTier.LOCAL_DATA,
                descriptionDe = "Erstellt Spotify-Playlists, fügt Songs hinzu oder speichert/entfernt Lieblingssongs.",
                descriptionEn = "Creates Spotify playlists, adds tracks to playlists, or saves/removes liked tracks.",
                params = listOf(
                    ToolParam("action", "string", required = true, enumValues = listOf("create_playlist", "add_tracks", "like_track", "unlike_track")),
                    ToolParam("name", "string", required = false, maxLength = 100),
                    ToolParam("description", "string", required = false, maxLength = 300),
                    ToolParam("playlist_id", "string", required = false, maxLength = 120),
                    ToolParam("track_uris", "string", required = false, maxLength = 500),
                    ToolParam("track_id", "string", required = false, maxLength = 120),
                    ToolParam("public", "boolean", required = false, defaultValue = false)
                ),
                keywordsDe = listOf("spotify", "playlist", "erstellen", "hinzufügen", "speichern", "liken", "herz", "lieblingssongs"),
                keywordsEn = listOf("spotify", "playlist", "create", "add", "save", "like", "unlike"),
                handler = { args, _ ->
                    when ((args["action"] as? String).orEmpty().lowercase()) {
                        "create_playlist" -> {
                            val r = spotify.createPlaylist(
                                name = (args["name"] as? String).orEmpty(),
                                description = (args["description"] as? String).orEmpty(),
                                isPublic = (args["public"] as? Boolean) ?: false
                            )
                            if (!r.ok || r.data == null) ToolResult(false, r.message)
                            else ToolResult(true, "Playlist erstellt: '${r.data.name}' | id=${r.data.id} | uri=${r.data.uri}")
                        }
                        "add_tracks" -> {
                            val pid = (args["playlist_id"] as? String).orEmpty()
                            val rawUris = (args["track_uris"] as? String).orEmpty()
                                .split(',', ';', '\n')
                                .mapNotNull { token ->
                                    val t = token.trim()
                                    if (t.isEmpty()) null else resolvePlayableUri(spotify, t, tracksOnly = true)
                                }
                            val r = spotify.addTracksToPlaylist(pid, rawUris)
                            ToolResult(r.ok, if (r.ok) (r.data ?: "Hinzugefügt.") else r.message)
                        }
                        "like_track" -> {
                            val tid = (args["track_id"] as? String).orEmpty()
                            val r = spotify.saveTracks(listOf(tid))
                            ToolResult(r.ok, if (r.ok) (r.data ?: "Gespeichert.") else r.message)
                        }
                        "unlike_track" -> {
                            val tid = (args["track_id"] as? String).orEmpty()
                            val r = spotify.removeSavedTracks(listOf(tid))
                            ToolResult(r.ok, if (r.ok) (r.data ?: "Entfernt.") else r.message)
                        }
                        else -> ToolResult(false, "Unbekannte spotify_playlist_manage-Aktion.")
                    }
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "spotify_jam",
                category = "media",
                permission = PermissionLevel.CONFIRM_REQUIRED,
                actionTier = ActionTier.DEVICE_SYSTEM,
                descriptionDe = "Spotify Jam Steuerung: Status prüfen, Jam-Link öffnen, Spotify-Jam-UI starten oder Songs in die Jam-Warteschlange legen.",
                descriptionEn = "Spotify Jam control: check status, join via Jam invite link, open Spotify Jam UI, or queue tracks into active Jam.",
                params = listOf(
                    ToolParam("action", "string", required = true, enumValues = listOf("status", "open_jam", "join_link", "add_to_jam_queue")),
                    ToolParam("jam_url", "string", required = false, maxLength = 240),
                    ToolParam("track_uri_or_query", "string", required = false, maxLength = 160),
                    ToolParam("device_name", "string", required = false, maxLength = 80)
                ),
                keywordsDe = listOf("jam", "spotify jam", "party", "gemeinsam", "warteschlange", "einladung", "beitreten"),
                keywordsEn = listOf("jam", "spotify jam", "party", "queue", "join", "invite"),
                handler = { args, _ ->
                    if (!deviceControlAllowedProvider()) return@ToolSpec ToolResult(false, "Gerätesteuerung ist in den Einstellungen deaktiviert.")
                    when ((args["action"] as? String).orEmpty().lowercase()) {
                        "status" -> {
                            val pb = spotify.getPlaybackState()
                            if (!pb.ok) return@ToolSpec ToolResult(false, pb.message)
                            val st = pb.data
                            if (st == null) {
                                ToolResult(true, "Keine aktive Spotify-Session. Starte einen Jam in Spotify oder tritt per Jam-Link bei.")
                            } else {
                                val dev = st.device?.let { "${it.name} (${it.type})" } ?: "Unbekannt"
                                val tr = st.track?.let { "${it.name} — ${it.artists}" } ?: "-"
                                ToolResult(
                                    true,
                                    "Aktive Spotify-Session auf '$dev': $tr (${if (st.isPlaying) "PLAYING" else "PAUSED"}). " +
                                        "Hinweis: Spotify bietet keine öffentliche Jam-Host/Teilnehmer-API, aber Warteschlange (add_to_jam_queue) und Wiedergabesteuerung laufen direkt über diese aktive Session."
                                )
                            }
                        }
                        "open_jam" -> {
                            val (ok, msg) = media.openSpotifyJam("")
                            ToolResult(ok, msg)
                        }
                        "join_link" -> {
                            val url = (args["jam_url"] as? String).orEmpty()
                            if (url.isBlank()) ToolResult(false, "Bitte jam_url angeben (https://spotify.com/jam/... oder spotify:jam:...).")
                            else {
                                val (ok, msg) = media.openSpotifyJam(url)
                                ToolResult(ok, msg)
                            }
                        }
                        "add_to_jam_queue" -> {
                            val q = (args["track_uri_or_query"] as? String).orEmpty()
                            val uri = resolvePlayableUri(spotify, q, tracksOnly = true)
                                ?: return@ToolSpec ToolResult(false, "Kein passender Spotify-Track für Jam-Warteschlange gefunden: '$q'.")
                            val dev = resolveSpotifyDeviceId(spotify, "", (args["device_name"] as? String).orEmpty())
                            if (dev.second != null) return@ToolSpec ToolResult(false, dev.second!!)
                            val r = spotify.addToQueue(uri, dev.first)
                            ToolResult(r.ok, if (r.ok) "Zur Jam-/Spotify-Warteschlange hinzugefügt: $uri" else r.message)
                        }
                        else -> ToolResult(false, "Unbekannte spotify_jam-Aktion.")
                    }
                }
            )
        )
    }

    private fun formatTracksResult(list: List<de.androaiagent.app.core.spotify.SpotifyTrack>, emptyMsg: String): ToolResult {
        if (list.isEmpty()) return ToolResult(true, emptyMsg)
        val txt = list.joinToString("\n") { t ->
            val durSec = t.durationMs / 1000L
            val min = durSec / 60
            val sec = durSec % 60
            val dur = if (durSec > 0) " (${min}:${sec.toString().padStart(2, '0')})" else ""
            "- ${t.name} — ${t.artists}$dur | uri=${t.uri}"
        }
        return ToolResult(true, txt, tainted = true)
    }

    private fun resolveSpotifyDeviceId(
        spotify: SpotifyApiClient,
        explicitId: String,
        deviceName: String
    ): Pair<String?, String?> {
        val idTrim = explicitId.trim()
        if (idTrim.isNotEmpty()) return idTrim to null
        val nameTrim = deviceName.trim()
        if (nameTrim.isEmpty()) return null to null
        val devRes = spotify.getDevices()
        if (!devRes.ok) return null to devRes.message
        val devices = devRes.data.orEmpty()
        val exact = devices.firstOrNull { it.name.equals(nameTrim, ignoreCase = true) }
        val fuzzy = exact ?: devices.firstOrNull {
            it.name.contains(nameTrim, ignoreCase = true) || it.type.contains(nameTrim, ignoreCase = true)
        }
        return if (fuzzy != null && fuzzy.id.isNotBlank()) {
            fuzzy.id to null
        } else {
            val avail = devices.joinToString(", ") { "${it.name} (${it.type})" }.ifBlank { "keine" }
            null to "Spotify-Gerät '$nameTrim' nicht gefunden. Verfügbar: $avail"
        }
    }

    private fun resolvePlayableUri(
        spotify: SpotifyApiClient,
        uriOrQuery: String,
        tracksOnly: Boolean = false
    ): String? {
        val clean = uriOrQuery.trim()
        if (clean.isEmpty()) return null
        if (clean.startsWith("spotify:", ignoreCase = true)) return clean
        if (clean.startsWith("https://open.spotify.com/", ignoreCase = true)) {
            val parts = clean.substringAfter("open.spotify.com/").substringBefore('?').split('/')
            if (parts.size >= 2) return "spotify:${parts[0]}:${parts[1]}"
        }
        val searchType = if (tracksOnly) "track" else "any"
        val res = spotify.search(clean, searchType, limit = 1)
        if (!res.ok) return null
        val line = res.data.orEmpty().lineSequence().firstOrNull { "uri=spotify:" in it } ?: return null
        return line.substringAfter("uri=").trim().takeIf { it.startsWith("spotify:") }
    }
}
