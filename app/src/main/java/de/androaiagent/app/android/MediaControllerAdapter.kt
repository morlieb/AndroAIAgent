package de.androaiagent.app.android

import android.app.SearchManager
import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.provider.MediaStore
import android.view.KeyEvent

data class NowPlayingSession(
    val appLabel: String,
    val packageName: String,
    val state: String,
    val title: String,
    val artist: String,
    val album: String,
    val positionMs: Long,
    val durationMs: Long,
    val playbackSpeed: Float
)

/**
 * Unified Android media adapter supporting active MediaSession inspection & seeking,
 * YouTube / YouTube Music search, Spotify search & autoplay, local MediaStore audio playback,
 * and safe fallback via AudioManager media key dispatch.
 */
class MediaControllerAdapter(private val context: Context) {

    fun getActiveSessions(): Pair<Boolean, List<NowPlayingSession>> {
        val msm = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
            ?: return false to emptyList()
        val comp = ComponentName(context, AgentNotificationListenerService::class.java)
        val controllers = try {
            msm.getActiveSessions(comp)
        } catch (_: SecurityException) {
            return false to emptyList()
        } catch (_: Exception) {
            return false to emptyList()
        }

        val sessions = controllers.map { c ->
            val pkg = c.packageName.orEmpty()
            val appLabel = runCatching {
                val ai = context.packageManager.getApplicationInfo(pkg, 0)
                context.packageManager.getApplicationLabel(ai).toString()
            }.getOrDefault(pkg.substringAfterLast('.'))
            val pb = c.playbackState
            val stateStr = when (pb?.state) {
                PlaybackState.STATE_PLAYING -> "PLAYING"
                PlaybackState.STATE_PAUSED -> "PAUSED"
                PlaybackState.STATE_BUFFERING -> "BUFFERING"
                PlaybackState.STATE_STOPPED -> "STOPPED"
                else -> "NONE"
            }
            val md = c.metadata
            NowPlayingSession(
                appLabel = appLabel,
                packageName = pkg,
                state = stateStr,
                title = md?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty(),
                artist = md?.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty(),
                album = md?.getString(MediaMetadata.METADATA_KEY_ALBUM).orEmpty(),
                positionMs = (pb?.position ?: 0L).coerceAtLeast(0L),
                durationMs = (md?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L).coerceAtLeast(0L),
                playbackSpeed = pb?.playbackSpeed ?: 1.0f
            )
        }
        return true to sessions
    }

    private fun findController(appFilter: String): MediaController? {
        val msm = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager ?: return null
        val comp = ComponentName(context, AgentNotificationListenerService::class.java)
        val controllers = runCatching { msm.getActiveSessions(comp) }.getOrNull() ?: return null
        if (controllers.isEmpty()) return null
        val filter = appFilter.trim().lowercase()
        val matching = if (filter.isNotEmpty()) {
            controllers.filter { c ->
                val pkg = c.packageName.orEmpty().lowercase()
                val label = runCatching {
                    val ai = context.packageManager.getApplicationInfo(pkg, 0)
                    context.packageManager.getApplicationLabel(ai).toString().lowercase()
                }.getOrDefault("")
                filter in pkg || filter in label
            }
        } else controllers
        return matching.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: matching.firstOrNull()
    }

    fun controlPlayback(
        command: String,
        positionSeconds: Int? = null,
        appFilter: String = ""
    ): Pair<Boolean, String> {
        val cmd = command.trim().lowercase()
        val controller = findController(appFilter)
        if (controller != null) {
            val controls = controller.transportControls
            val curPos = (controller.playbackState?.position ?: 0L).coerceAtLeast(0L)
            val dur = (controller.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: Long.MAX_VALUE).coerceAtLeast(0L)
            val label = runCatching {
                val ai = context.packageManager.getApplicationInfo(controller.packageName, 0)
                context.packageManager.getApplicationLabel(ai).toString()
            }.getOrDefault(controller.packageName)

            val handled = runCatching {
                when (cmd) {
                    "play" -> controls.play()
                    "pause" -> controls.pause()
                    "stop" -> controls.stop()
                    "next", "weiter" -> controls.skipToNext()
                    "previous", "prev", "zurück" -> controls.skipToPrevious()
                    "fast_forward" -> controls.fastForward()
                    "rewind" -> controls.rewind()
                    "seek_forward_15s" -> controls.seekTo((curPos + 15_000L).coerceAtMost(dur))
                    "seek_backward_15s" -> controls.seekTo((curPos - 15_000L).coerceAtLeast(0L))
                    "seek_to" -> {
                        val targetMs = ((positionSeconds ?: 0).coerceAtLeast(0) * 1000L).coerceAtMost(dur)
                        controls.seekTo(targetMs)
                    }
                    else -> {
                        if (controller.playbackState?.state == PlaybackState.STATE_PLAYING) controls.pause()
                        else controls.play()
                    }
                }
                true
            }.getOrDefault(false)
            if (handled) {
                val extra = if (cmd == "seek_to" && positionSeconds != null) " (${positionSeconds}s)" else ""
                return true to "Medienbefehl '$cmd'$extra an $label gesendet."
            }
        }

        // Fallback via AudioManager media key dispatch
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val keyCode = when (cmd) {
            "next", "weiter" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "previous", "prev", "zurück" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
            "play" -> KeyEvent.KEYCODE_MEDIA_PLAY
            "stop" -> KeyEvent.KEYCODE_MEDIA_STOP
            "fast_forward", "seek_forward_15s" -> KeyEvent.KEYCODE_MEDIA_FAST_FORWARD
            "rewind", "seek_backward_15s" -> KeyEvent.KEYCODE_MEDIA_REWIND
            "seek_to" -> return false to "Direktes Springen (seek_to) erfordert eine aktive Medien-Session (Benachrichtigungszugriff aktivieren)."
            else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
        }
        return try {
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
            true to "Medienbefehl gesendet (Fallback-Key): $cmd"
        } catch (e: Exception) {
            false to "Mediensteuerung fehlgeschlagen: ${e.message}"
        }
    }

    fun searchYouTube(
        query: String,
        target: String = "youtube",
        autoplay: Boolean = false
    ): Pair<Boolean, String> {
        val q = query.trim()
        if (q.isEmpty()) return false to "Suchbegriff fehlt."
        val isMusic = target.equals("youtube_music", ignoreCase = true)
        val pkg = if (isMusic) "com.google.android.apps.youtube.music" else "com.google.android.youtube"
        val webUrl = if (isMusic) {
            "https://music.youtube.com/search?q=${Uri.encode(q)}"
        } else {
            "https://www.youtube.com/results?search_query=${Uri.encode(q)}"
        }
        val label = if (isMusic) "YouTube Music" else "YouTube"

        if (autoplay) {
            val playIntent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
                setPackage(pkg)
                putExtra(SearchManager.QUERY, q)
                putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (tryLaunch(playIntent)) {
                return true to "$label gestartet (Autoplay-Suche): '$q'."
            }
        }

        val searchIntent = Intent(Intent.ACTION_SEARCH).apply {
            setPackage(pkg)
            putExtra(SearchManager.QUERY, q)
            putExtra("query", q)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (tryLaunch(searchIntent)) {
            return true to "$label Suche geöffnet: '$q'."
        }

        val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse(webUrl)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return if (tryLaunch(webIntent)) {
            true to "$label im Browser geöffnet: '$q'."
        } else {
            false to "Weder $label noch ein Browser konnte geöffnet werden."
        }
    }

    fun searchSpotify(
        query: String,
        mediaType: String = "any",
        artist: String = "",
        autoplay: Boolean = true
    ): Pair<Boolean, String> {
        val q = query.trim()
        val art = artist.trim()
        if (q.isEmpty() && art.isEmpty()) return false to "Suchbegriff fehlt."
        val fullQuery = if (art.isNotEmpty() && !q.contains(art, ignoreCase = true)) "$art $q".trim() else q
        val pkg = "com.spotify.music"

        val focus = when (mediaType.lowercase()) {
            "song", "track" -> MediaStore.Audio.Media.ENTRY_CONTENT_TYPE
            "artist" -> MediaStore.Audio.Artists.ENTRY_CONTENT_TYPE
            "album" -> MediaStore.Audio.Albums.ENTRY_CONTENT_TYPE
            "playlist" -> MediaStore.Audio.Playlists.ENTRY_CONTENT_TYPE
            else -> "vnd.android.cursor.item/*"
        }

        if (autoplay) {
            val playIntent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
                setPackage(pkg)
                putExtra(SearchManager.QUERY, fullQuery)
                putExtra(MediaStore.EXTRA_MEDIA_FOCUS, focus)
                if (q.isNotEmpty()) putExtra(MediaStore.EXTRA_MEDIA_TITLE, q)
                if (art.isNotEmpty()) putExtra(MediaStore.EXTRA_MEDIA_ARTIST, art)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (tryLaunch(playIntent)) {
                return true to "Spotify Wiedergabe gestartet: '$fullQuery' ($mediaType)."
            }
        }

        val appSearch = Intent(Intent.ACTION_VIEW, Uri.parse("spotify:search:${Uri.encode(fullQuery)}")).apply {
            setPackage(pkg)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (tryLaunch(appSearch)) {
            return true to "Spotify Suche geöffnet: '$fullQuery'."
        }

        val webSearch = Intent(Intent.ACTION_VIEW, Uri.parse("https://open.spotify.com/search/${Uri.encode(fullQuery)}")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return if (tryLaunch(webSearch)) {
            true to "Spotify Web-Suche geöffnet: '$fullQuery'."
        } else {
            false to "Spotify konnte nicht geöffnet werden."
        }
    }

    fun playAnything(
        query: String,
        provider: String = "auto",
        autoplay: Boolean = true
    ): Pair<Boolean, String> {
        val q = query.trim()
        if (q.isEmpty()) return false to "Suchbegriff oder URL fehlt."
        val lower = q.lowercase()
        if (lower.startsWith("https://youtu.be/") ||
            lower.startsWith("https://youtube.com/") ||
            lower.startsWith("https://www.youtube.com/") ||
            lower.startsWith("https://music.youtube.com/") ||
            lower.startsWith("https://open.spotify.com/") ||
            lower.startsWith("spotify:")
        ) {
            val viewIntent = Intent(Intent.ACTION_VIEW, Uri.parse(q)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return if (tryLaunch(viewIntent)) true to "Medien-Link geöffnet: $q"
            else false to "Konnte Link nicht öffnen: $q"
        }

        return when (provider.lowercase()) {
            "youtube" -> searchYouTube(q, target = "youtube", autoplay = autoplay)
            "youtube_music" -> searchYouTube(q, target = "youtube_music", autoplay = autoplay)
            "spotify" -> searchSpotify(q, mediaType = "any", autoplay = autoplay)
            "local" -> playLocalAudio(q)
            else -> {
                val action = if (autoplay) MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH else MediaStore.INTENT_ACTION_MEDIA_SEARCH
                val sysIntent = Intent(action).apply {
                    putExtra(SearchManager.QUERY, q)
                    putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (tryLaunch(sysIntent)) {
                    true to "Medien-Suche (${if (autoplay) "Autoplay" else "Suche"}) gestartet: '$q'."
                } else {
                    searchYouTube(q, target = "youtube", autoplay = autoplay)
                }
            }
        }
    }

    private fun playLocalAudio(query: String): Pair<Boolean, String> {
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST
        )
        val sel = "${MediaStore.Audio.Media.TITLE} LIKE ? OR ${MediaStore.Audio.Media.ARTIST} LIKE ? OR ${MediaStore.Audio.Media.DISPLAY_NAME} LIKE ?"
        val arg = "%$query%"
        val match = runCatching {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                sel,
                arrayOf(arg, arg, arg),
                "${MediaStore.Audio.Media.TITLE} ASC"
            )?.use { c ->
                if (c.moveToFirst()) {
                    Triple(c.getLong(0), c.getString(1).orEmpty(), c.getString(2).orEmpty())
                } else null
            }
        }.getOrNull() ?: return false to "Keine lokale Audio-Datei passend zu '$query' gefunden."

        val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, match.first)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "audio/*")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return if (tryLaunch(intent)) {
            true to "Lokale Wiedergabe gestartet: ${match.second} (${match.third.ifBlank { "Unbekannt" }})."
        } else {
            false to "Kein lokaler Audio-Player verfügbar."
        }
    }

    fun openSpotifyJam(jamUrl: String = ""): Pair<Boolean, String> {
        val raw = jamUrl.trim()
        val pkg = "com.spotify.music"
        if (raw.isNotEmpty()) {
            val valid = raw.startsWith("https://spotify.com/", ignoreCase = true) ||
                raw.startsWith("https://open.spotify.com/", ignoreCase = true) ||
                raw.startsWith("https://spotify.link/", ignoreCase = true) ||
                raw.startsWith("spotify:", ignoreCase = true)
            if (!valid) return false to "Ungültiger Spotify Jam-Link: '$raw'"
            val joinIntent = Intent(Intent.ACTION_VIEW, Uri.parse(raw)).apply {
                setPackage(pkg)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (tryLaunch(joinIntent)) {
                return true to "Spotify Jam-Link in Spotify geöffnet: $raw"
            }
            val fallbackWeb = Intent(Intent.ACTION_VIEW, Uri.parse(raw)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (tryLaunch(fallbackWeb)) {
                return true to "Spotify Jam-Link im Browser geöffnet: $raw"
            }
            return false to "Konnte Spotify Jam-Link nicht öffnen."
        }
        val launch = context.packageManager.getLaunchIntentForPackage(pkg)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (launch != null && tryLaunch(launch)) {
            return true to "Spotify geöffnet. Hinweis: Spotify bietet keine öffentliche API zum Starten/Beenden eines Jams — bitte dort kurz auf das Geräte-/Jam-Symbol tippen; die Song-Warteschlange & Steuerung laufen anschließend direkt über den Agenten."
        }
        return false to "Spotify-App (com.spotify.music) ist nicht installiert."
    }

    private fun tryLaunch(intent: Intent): Boolean = runCatching {
        context.startActivity(intent)
        true
    }.getOrDefault(false)
}
