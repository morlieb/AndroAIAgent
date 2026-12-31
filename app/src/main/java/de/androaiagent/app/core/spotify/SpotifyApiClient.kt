package de.androaiagent.app.core.spotify

import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

data class SpotifyTokens(
    val accessToken: String,
    val refreshToken: String,
    val expiresAtMs: Long,
    val scope: String = ""
) {
    fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean =
        accessToken.isBlank() || (expiresAtMs > 0L && nowMs >= expiresAtMs - 60_000L)
}

data class SpotifyDevice(
    val id: String,
    val name: String,
    val type: String,
    val isActive: Boolean,
    val isRestricted: Boolean,
    val volumePercent: Int
)

data class SpotifyPlaylist(
    val id: String,
    val name: String,
    val owner: String,
    val trackCount: Int,
    val isPublic: Boolean,
    val uri: String
)

data class SpotifyTrack(
    val id: String,
    val name: String,
    val artists: String,
    val album: String,
    val durationMs: Long,
    val uri: String
)

data class SpotifyPlaybackState(
    val isPlaying: Boolean,
    val device: SpotifyDevice?,
    val track: SpotifyTrack?,
    val progressMs: Long,
    val shuffleState: Boolean,
    val repeatState: String,
    val contextType: String,
    val contextUri: String
)

data class SpotifyApiResult<T>(
    val ok: Boolean,
    val data: T? = null,
    val message: String = "",
    val statusCode: Int = 0
)

/**
 * Pure Kotlin Spotify Web API + OAuth 2.0 PKCE client (no Client Secret required).
 * Supports playback control, Spotify Connect device listing & transfer, user playlists/liked/top/recent tracks,
 * search with real URIs, playlist editing, and queue control (including active Spotify Jam sessions).
 */
class SpotifyApiClient(
    private val clientIdProvider: () -> String,
    private val tokensProvider: () -> SpotifyTokens,
    private val tokensSaver: (SpotifyTokens) -> Unit,
    private val offlineOnlyProvider: () -> Boolean,
    private val timeoutMs: Int = 20_000
) {
    companion object {
        const val REDIRECT_URI = "androaiagent://spotify-callback"
        const val AUTH_URL = "https://accounts.spotify.com/authorize"
        const val TOKEN_URL = "https://accounts.spotify.com/api/token"
        const val API_BASE = "https://api.spotify.com/v1"

        val SCOPES = listOf(
            "user-read-playback-state",
            "user-modify-playback-state",
            "user-read-currently-playing",
            "user-library-read",
            "user-library-modify",
            "playlist-read-private",
            "playlist-read-collaborative",
            "playlist-modify-private",
            "playlist-modify-public",
            "user-read-recently-played",
            "user-top-read"
        ).joinToString(" ")

        fun generateCodeVerifier(): String {
            val bytes = ByteArray(64)
            SecureRandom().nextBytes(bytes)
            return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes).take(96)
        }

        fun generateCodeChallenge(verifier: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
        }

        fun generateState(): String {
            val bytes = ByteArray(16)
            SecureRandom().nextBytes(bytes)
            return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        }

        fun buildAuthorizeUrl(clientId: String, codeChallenge: String, state: String): String {
            return Uri.parse(AUTH_URL).buildUpon()
                .appendQueryParameter("client_id", clientId.trim())
                .appendQueryParameter("response_type", "code")
                .appendQueryParameter("redirect_uri", REDIRECT_URI)
                .appendQueryParameter("code_challenge_method", "S256")
                .appendQueryParameter("code_challenge", codeChallenge)
                .appendQueryParameter("state", state)
                .appendQueryParameter("scope", SCOPES)
                .build()
                .toString()
        }

        internal fun parseDevicesJson(jsonStr: String): List<SpotifyDevice> {
            val arr = JSONObject(jsonStr).optJSONArray("devices") ?: return emptyList()
            val out = mutableListOf<SpotifyDevice>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                out.add(
                    SpotifyDevice(
                        id = o.optString("id", ""),
                        name = o.optString("name", "Unbekannt"),
                        type = o.optString("type", "Unknown"),
                        isActive = o.optBoolean("is_active", false),
                        isRestricted = o.optBoolean("is_restricted", false),
                        volumePercent = o.optInt("volume_percent", -1)
                    )
                )
            }
            return out
        }

        internal fun parsePlaylistsJson(jsonStr: String): List<SpotifyPlaylist> {
            val arr = JSONObject(jsonStr).optJSONArray("items") ?: return emptyList()
            val out = mutableListOf<SpotifyPlaylist>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val tracksObj = o.optJSONObject("tracks") ?: o.optJSONObject("items")
                val ownerObj = o.optJSONObject("owner")
                out.add(
                    SpotifyPlaylist(
                        id = o.optString("id", ""),
                        name = o.optString("name", "Unbenannt"),
                        owner = ownerObj?.optString("display_name", "").orEmpty(),
                        trackCount = tracksObj?.optInt("total", 0) ?: 0,
                        isPublic = o.optBoolean("public", false),
                        uri = o.optString("uri", "")
                    )
                )
            }
            return out
        }

        internal fun parseTrackObject(o: JSONObject?): SpotifyTrack? {
            if (o == null) return null
            val id = o.optString("id", "")
            val name = o.optString("name", "")
            if (name.isBlank() && id.isBlank()) return null
            val artistsArr = o.optJSONArray("artists")
            val artists = buildList {
                if (artistsArr != null) {
                    for (i in 0 until artistsArr.length()) {
                        val a = artistsArr.optJSONObject(i)?.optString("name", "").orEmpty()
                        if (a.isNotBlank()) add(a)
                    }
                }
            }.joinToString(", ")
            val album = o.optJSONObject("album")?.optString("name", "").orEmpty()
            return SpotifyTrack(
                id = id,
                name = name,
                artists = artists,
                album = album,
                durationMs = o.optLong("duration_ms", 0L),
                uri = o.optString("uri", if (id.isNotBlank()) "spotify:track:$id" else "")
            )
        }

        internal fun parseTracksWrapperList(jsonStr: String): List<SpotifyTrack> {
            val arr = JSONObject(jsonStr).optJSONArray("items") ?: return emptyList()
            val out = mutableListOf<SpotifyTrack>()
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val trackObj = item.optJSONObject("track") ?: item.optJSONObject("item") ?: item
                parseTrackObject(trackObj)?.let { out.add(it) }
            }
            return out
        }

        internal fun parsePlaybackStateJson(jsonStr: String): SpotifyPlaybackState? {
            if (jsonStr.isBlank()) return null
            val o = JSONObject(jsonStr)
            val devObj = o.optJSONObject("device")
            val dev = if (devObj != null) {
                SpotifyDevice(
                    id = devObj.optString("id", ""),
                    name = devObj.optString("name", ""),
                    type = devObj.optString("type", ""),
                    isActive = devObj.optBoolean("is_active", true),
                    isRestricted = devObj.optBoolean("is_restricted", false),
                    volumePercent = devObj.optInt("volume_percent", -1)
                )
            } else null
            val ctx = o.optJSONObject("context")
            return SpotifyPlaybackState(
                isPlaying = o.optBoolean("is_playing", false),
                device = dev,
                track = parseTrackObject(o.optJSONObject("item")),
                progressMs = o.optLong("progress_ms", 0L),
                shuffleState = o.optBoolean("shuffle_state", false),
                repeatState = o.optString("repeat_state", "off"),
                contextType = ctx?.optString("type", "").orEmpty(),
                contextUri = ctx?.optString("uri", "").orEmpty()
            )
        }
    }

    fun exchangeAuthorizationCode(clientId: String, code: String, codeVerifier: String): SpotifyApiResult<SpotifyTokens> {
        val form = listOf(
            "client_id" to clientId.trim(),
            "grant_type" to "authorization_code",
            "code" to code.trim(),
            "redirect_uri" to REDIRECT_URI,
            "code_verifier" to codeVerifier
        ).joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }
        return postTokenForm(form, fallbackRefresh = "")
    }

    fun refreshAccessToken(clientId: String, refreshToken: String): SpotifyApiResult<SpotifyTokens> {
        if (refreshToken.isBlank()) return SpotifyApiResult(false, message = "Kein Spotify Refresh-Token vorhanden.")
        val form = listOf(
            "client_id" to clientId.trim(),
            "grant_type" to "refresh_token",
            "refresh_token" to refreshToken.trim()
        ).joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }
        return postTokenForm(form, fallbackRefresh = refreshToken.trim())
    }

    private fun postTokenForm(formBody: String, fallbackRefresh: String): SpotifyApiResult<SpotifyTokens> {
        if (offlineOnlyProvider()) {
            return SpotifyApiResult(false, message = "Offline-Only-Modus ist aktiv. Bitte unter System → Sicherheit deaktivieren.")
        }
        return try {
            val conn = (URL(TOKEN_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                doOutput = true
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            }
            val bytes = formBody.toByteArray(Charsets.UTF_8)
            conn.setFixedLengthStreamingMode(bytes.size)
            conn.outputStream.use { it.write(bytes) }
            val status = conn.responseCode
            val raw = readStream(if (status in 200..299) conn.inputStream else conn.errorStream)
            conn.disconnect()
            if (status !in 200..299) {
                return SpotifyApiResult(false, message = "Spotify OAuth HTTP $status: ${extractErrorMessage(raw)}", statusCode = status)
            }
            val obj = JSONObject(raw)
            val access = obj.optString("access_token", "")
            val refresh = obj.optString("refresh_token", "").ifBlank { fallbackRefresh }
            val expiresIn = obj.optLong("expires_in", 3600L)
            val scope = obj.optString("scope", "")
            if (access.isBlank()) return SpotifyApiResult(false, message = "Leeres Spotify Access-Token erhalten.")
            val tokens = SpotifyTokens(
                accessToken = access,
                refreshToken = refresh,
                expiresAtMs = System.currentTimeMillis() + expiresIn * 1000L,
                scope = scope
            )
            tokensSaver(tokens)
            SpotifyApiResult(true, data = tokens, message = "Spotify verbunden.", statusCode = status)
        } catch (e: Exception) {
            SpotifyApiResult(false, message = "Spotify OAuth Fehler: ${e.message}")
        }
    }

    private fun ensureValidAccessToken(): SpotifyApiResult<String> {
        if (offlineOnlyProvider()) {
            return SpotifyApiResult(false, message = "Offline-Only-Modus ist aktiv (System → Sicherheit → Offline-Only aus für Spotify Web API).")
        }
        val cid = clientIdProvider().trim()
        val cur = tokensProvider()
        if (cid.isBlank() || (cur.accessToken.isBlank() && cur.refreshToken.isBlank())) {
            return SpotifyApiResult(
                false,
                message = "Spotify-Konto nicht verbunden. Bitte unter System → Externe API → Spotify verbinden."
            )
        }
        if (!cur.isExpired()) {
            return SpotifyApiResult(true, data = cur.accessToken)
        }
        val refreshed = refreshAccessToken(cid, cur.refreshToken)
        return if (refreshed.ok && refreshed.data != null) {
            SpotifyApiResult(true, data = refreshed.data.accessToken)
        } else {
            SpotifyApiResult(false, message = refreshed.message.ifBlank { "Spotify-Token abgelaufen. Bitte neu verbinden." })
        }
    }

    private fun request(
        method: String,
        pathWithQuery: String,
        jsonBody: JSONObject? = null
    ): SpotifyApiResult<String> {
        val tokRes = ensureValidAccessToken()
        if (!tokRes.ok || tokRes.data.isNullOrBlank()) {
            return SpotifyApiResult(false, message = tokRes.message)
        }
        val url = if (pathWithQuery.startsWith("http")) pathWithQuery else "$API_BASE$pathWithQuery"
        return try {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                setRequestProperty("Authorization", "Bearer ${tokRes.data}")
                setRequestProperty("Accept", "application/json")
                if (jsonBody != null || method in setOf("POST", "PUT", "DELETE")) {
                    doOutput = jsonBody != null
                    if (jsonBody != null) {
                        setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    }
                }
            }
            if (jsonBody != null) {
                val bytes = jsonBody.toString().toByteArray(Charsets.UTF_8)
                conn.setFixedLengthStreamingMode(bytes.size)
                conn.outputStream.use { it.write(bytes) }
            }
            val status = conn.responseCode
            val raw = readStream(if (status in 200..299) conn.inputStream else conn.errorStream)
            conn.disconnect()
            if (status in 200..299) {
                SpotifyApiResult(true, data = raw, statusCode = status)
            } else {
                val detail = extractErrorMessage(raw)
                val hint = when {
                    status == 403 && detail.contains("premium", ignoreCase = true) -> " (Spotify Premium für Playback-Steuerung nötig)"
                    status == 404 && detail.contains("device", ignoreCase = true) -> " (Kein aktives Spotify-Gerät — erst Gerät per spotify_devices prüfen)"
                    else -> ""
                }
                SpotifyApiResult(false, message = "Spotify API HTTP $status: $detail$hint", statusCode = status)
            }
        } catch (e: Exception) {
            SpotifyApiResult(false, message = "Spotify Netzwerkfehler: ${e.message}")
        }
    }

    fun getCurrentUserProfile(): SpotifyApiResult<String> {
        val r = request("GET", "/me")
        if (!r.ok) return SpotifyApiResult(false, message = r.message, statusCode = r.statusCode)
        val obj = JSONObject(r.data ?: "{}")
        val name = obj.optString("display_name", obj.optString("id", "Spotify"))
        val product = obj.optString("product", "")
        return SpotifyApiResult(true, data = "$name ($product)".trim(), statusCode = r.statusCode)
    }

    fun getDevices(): SpotifyApiResult<List<SpotifyDevice>> {
        val r = request("GET", "/me/player/devices")
        if (!r.ok) return SpotifyApiResult(false, message = r.message, statusCode = r.statusCode)
        return SpotifyApiResult(true, data = parseDevicesJson(r.data.orEmpty()), statusCode = r.statusCode)
    }

    fun getPlaybackState(): SpotifyApiResult<SpotifyPlaybackState?> {
        val r = request("GET", "/me/player")
        if (!r.ok) return SpotifyApiResult(false, message = r.message, statusCode = r.statusCode)
        if (r.statusCode == 204 || r.data.isNullOrBlank()) {
            return SpotifyApiResult(true, data = null, message = "Aktuell keine aktive Spotify-Session.", statusCode = r.statusCode)
        }
        return SpotifyApiResult(true, data = parsePlaybackStateJson(r.data), statusCode = r.statusCode)
    }

    fun transferPlayback(deviceId: String, play: Boolean = true): SpotifyApiResult<String> {
        val body = JSONObject()
            .put("device_ids", JSONArray().put(deviceId))
            .put("play", play)
        val r = request("PUT", "/me/player", body)
        return if (r.ok) SpotifyApiResult(true, data = "Wiedergabe auf Gerät übertragen.", statusCode = r.statusCode)
        else SpotifyApiResult(false, message = r.message, statusCode = r.statusCode)
    }

    fun getMyPlaylists(limit: Int = 25, offset: Int = 0): SpotifyApiResult<List<SpotifyPlaylist>> {
        val r = request("GET", "/me/playlists?limit=${limit.coerceIn(1, 50)}&offset=${offset.coerceAtLeast(0)}")
        if (!r.ok) return SpotifyApiResult(false, message = r.message, statusCode = r.statusCode)
        return SpotifyApiResult(true, data = parsePlaylistsJson(r.data.orEmpty()), statusCode = r.statusCode)
    }

    fun getPlaylistTracks(playlistId: String, limit: Int = 25, offset: Int = 0): SpotifyApiResult<List<SpotifyTrack>> {
        val cleanId = playlistId.substringAfterLast(':').substringAfterLast('/').substringBefore('?').trim()
        if (cleanId.isBlank()) return SpotifyApiResult(false, message = "Playlist-ID fehlt.")
        val r = request("GET", "/playlists/${URLEncoder.encode(cleanId, "UTF-8")}/tracks?limit=${limit.coerceIn(1, 50)}&offset=${offset.coerceAtLeast(0)}")
        if (!r.ok) return SpotifyApiResult(false, message = r.message, statusCode = r.statusCode)
        return SpotifyApiResult(true, data = parseTracksWrapperList(r.data.orEmpty()), statusCode = r.statusCode)
    }

    fun getSavedTracks(limit: Int = 25, offset: Int = 0): SpotifyApiResult<List<SpotifyTrack>> {
        val r = request("GET", "/me/tracks?limit=${limit.coerceIn(1, 50)}&offset=${offset.coerceAtLeast(0)}")
        if (!r.ok) return SpotifyApiResult(false, message = r.message, statusCode = r.statusCode)
        return SpotifyApiResult(true, data = parseTracksWrapperList(r.data.orEmpty()), statusCode = r.statusCode)
    }

    fun getRecentlyPlayed(limit: Int = 20): SpotifyApiResult<List<SpotifyTrack>> {
        val r = request("GET", "/me/player/recently-played?limit=${limit.coerceIn(1, 50)}")
        if (!r.ok) return SpotifyApiResult(false, message = r.message, statusCode = r.statusCode)
        return SpotifyApiResult(true, data = parseTracksWrapperList(r.data.orEmpty()), statusCode = r.statusCode)
    }

    fun getTopTracks(timeRange: String = "medium_term", limit: Int = 20): SpotifyApiResult<List<SpotifyTrack>> {
        val range = if (timeRange in setOf("short_term", "medium_term", "long_term")) timeRange else "medium_term"
        val r = request("GET", "/me/top/tracks?time_range=$range&limit=${limit.coerceIn(1, 50)}")
        if (!r.ok) return SpotifyApiResult(false, message = r.message, statusCode = r.statusCode)
        return SpotifyApiResult(true, data = parseTracksWrapperList(r.data.orEmpty()), statusCode = r.statusCode)
    }

    fun getTopArtists(timeRange: String = "medium_term", limit: Int = 20): SpotifyApiResult<List<Pair<String, String>>> {
        val range = if (timeRange in setOf("short_term", "medium_term", "long_term")) timeRange else "medium_term"
        val r = request("GET", "/me/top/artists?time_range=$range&limit=${limit.coerceIn(1, 50)}")
        if (!r.ok) return SpotifyApiResult(false, message = r.message, statusCode = r.statusCode)
        val arr = JSONObject(r.data.orEmpty()).optJSONArray("items") ?: JSONArray()
        val out = mutableListOf<Pair<String, String>>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(o.optString("name", "?") to o.optString("uri", ""))
        }
        return SpotifyApiResult(true, data = out, statusCode = r.statusCode)
    }

    fun search(query: String, type: String = "track", limit: Int = 10): SpotifyApiResult<String> {
        val q = query.trim()
        if (q.isBlank()) return SpotifyApiResult(false, message = "Suchbegriff fehlt.")
        val validTypes = when (type.lowercase()) {
            "song", "track" -> "track"
            "artist" -> "artist"
            "album" -> "album"
            "playlist" -> "playlist"
            "show", "podcast" -> "show"
            else -> "track,artist,album,playlist"
        }
        val r = request("GET", "/search?q=${URLEncoder.encode(q, "UTF-8")}&type=$validTypes&limit=${limit.coerceIn(1, 20)}")
        if (!r.ok) return SpotifyApiResult(false, message = r.message, statusCode = r.statusCode)
        val root = JSONObject(r.data.orEmpty())
        val lines = mutableListOf<String>()
        root.optJSONObject("tracks")?.optJSONArray("items")?.let { arr ->
            for (i in 0 until arr.length()) {
                parseTrackObject(arr.optJSONObject(i))?.let { t ->
                    lines.add("[Track] ${t.name} — ${t.artists} (${t.album}) | uri=${t.uri}")
                }
            }
        }
        root.optJSONObject("artists")?.optJSONArray("items")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                lines.add("[Artist] ${o.optString("name")} | uri=${o.optString("uri")}")
            }
        }
        root.optJSONObject("albums")?.optJSONArray("items")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val art = o.optJSONArray("artists")?.optJSONObject(0)?.optString("name", "").orEmpty()
                lines.add("[Album] ${o.optString("name")} — $art | uri=${o.optString("uri")}")
            }
        }
        root.optJSONObject("playlists")?.optJSONArray("items")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val owner = o.optJSONObject("owner")?.optString("display_name", "").orEmpty()
                lines.add("[Playlist] ${o.optString("name")} ($owner) | uri=${o.optString("uri")}")
            }
        }
        root.optJSONObject("shows")?.optJSONArray("items")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                lines.add("[Podcast] ${o.optString("name")} | uri=${o.optString("uri")}")
            }
        }
        return SpotifyApiResult(
            true,
            data = if (lines.isEmpty()) "Keine Spotify-Treffer für '$q'." else lines.joinToString("\n"),
            statusCode = r.statusCode
        )
    }

    fun play(uri: String? = null, deviceId: String? = null): SpotifyApiResult<String> {
        val devParam = deviceQuery(deviceId)
        val body = JSONObject()
        val cleanUri = uri?.trim().orEmpty()
        if (cleanUri.isNotEmpty()) {
            if (cleanUri.startsWith("spotify:track:") || cleanUri.startsWith("spotify:episode:")) {
                body.put("uris", JSONArray().put(cleanUri))
            } else {
                body.put("context_uri", cleanUri)
            }
        }
        val r = request("PUT", "/me/player/play$devParam", if (body.length() > 0) body else null)
        return if (r.ok) SpotifyApiResult(true, data = "Spotify Wiedergabe gestartet.", statusCode = r.statusCode)
        else SpotifyApiResult(false, message = r.message, statusCode = r.statusCode)
    }

    fun pause(deviceId: String? = null): SpotifyApiResult<String> {
        val r = request("PUT", "/me/player/pause${deviceQuery(deviceId)}")
        return if (r.ok) SpotifyApiResult(true, data = "Spotify pausiert.", statusCode = r.statusCode)
        else SpotifyApiResult(false, message = r.message, statusCode = r.statusCode)
    }

    fun next(deviceId: String? = null): SpotifyApiResult<String> {
        val r = request("POST", "/me/player/next${deviceQuery(deviceId)}")
        return if (r.ok) SpotifyApiResult(true, data = "Nächster Spotify-Titel.", statusCode = r.statusCode)
        else SpotifyApiResult(false, message = r.message, statusCode = r.statusCode)
    }

    fun previous(deviceId: String? = null): SpotifyApiResult<String> {
        val r = request("POST", "/me/player/previous${deviceQuery(deviceId)}")
        return if (r.ok) SpotifyApiResult(true, data = "Vorheriger Spotify-Titel.", statusCode = r.statusCode)
        else SpotifyApiResult(false, message = r.message, statusCode = r.statusCode)
    }

    fun seek(positionMs: Long, deviceId: String? = null): SpotifyApiResult<String> {
        val sep = if (deviceId.isNullOrBlank()) "?" else "&"
        val r = request("PUT", "/me/player/seek${deviceQuery(deviceId)}${sep}position_ms=${positionMs.coerceAtLeast(0L)}")
        return if (r.ok) SpotifyApiResult(true, data = "Position auf ${positionMs / 1000}s gesetzt.", statusCode = r.statusCode)
        else SpotifyApiResult(false, message = r.message, statusCode = r.statusCode)
    }

    fun addToQueue(trackUri: String, deviceId: String? = null): SpotifyApiResult<String> {
        val dev = if (!deviceId.isNullOrBlank()) "&device_id=${URLEncoder.encode(deviceId, "UTF-8")}" else ""
        val r = request("POST", "/me/player/queue?uri=${URLEncoder.encode(trackUri.trim(), "UTF-8")}$dev")
        return if (r.ok) SpotifyApiResult(true, data = "Zur Spotify-Warteschlange hinzugefügt: $trackUri", statusCode = r.statusCode)
        else SpotifyApiResult(false, message = r.message, statusCode = r.statusCode)
    }

    fun setShuffle(enabled: Boolean, deviceId: String? = null): SpotifyApiResult<String> {
        val dev = if (!deviceId.isNullOrBlank()) "&device_id=${URLEncoder.encode(deviceId, "UTF-8")}" else ""
        val r = request("PUT", "/me/player/shuffle?state=$enabled$dev")
        return if (r.ok) SpotifyApiResult(true, data = "Spotify Shuffle: ${if (enabled) "AN" else "AUS"}.", statusCode = r.statusCode)
        else SpotifyApiResult(false, message = r.message, statusCode = r.statusCode)
    }

    fun setRepeat(mode: String, deviceId: String? = null): SpotifyApiResult<String> {
        val safeMode = if (mode in setOf("track", "context", "off")) mode else "off"
        val dev = if (!deviceId.isNullOrBlank()) "&device_id=${URLEncoder.encode(deviceId, "UTF-8")}" else ""
        val r = request("PUT", "/me/player/repeat?state=$safeMode$dev")
        return if (r.ok) SpotifyApiResult(true, data = "Spotify Repeat: $safeMode.", statusCode = r.statusCode)
        else SpotifyApiResult(false, message = r.message, statusCode = r.statusCode)
    }

    fun setVolume(percent: Int, deviceId: String? = null): SpotifyApiResult<String> {
        val p = percent.coerceIn(0, 100)
        val dev = if (!deviceId.isNullOrBlank()) "&device_id=${URLEncoder.encode(deviceId, "UTF-8")}" else ""
        val r = request("PUT", "/me/player/volume?volume_percent=$p$dev")
        return if (r.ok) SpotifyApiResult(true, data = "Spotify Lautstärke auf $p% gesetzt.", statusCode = r.statusCode)
        else SpotifyApiResult(false, message = r.message, statusCode = r.statusCode)
    }

    fun saveTracks(trackIds: List<String>): SpotifyApiResult<String> {
        val ids = trackIds.map { it.substringAfterLast(':').trim() }.filter { it.isNotBlank() }.take(20)
        if (ids.isEmpty()) return SpotifyApiResult(false, message = "Keine gültige Track-ID.")
        val r = request("PUT", "/me/tracks?ids=${URLEncoder.encode(ids.joinToString(","), "UTF-8")}")
        return if (r.ok) SpotifyApiResult(true, data = "Track(s) zu Lieblingssongs hinzugefügt.", statusCode = r.statusCode)
        else SpotifyApiResult(false, message = r.message, statusCode = r.statusCode)
    }

    fun removeSavedTracks(trackIds: List<String>): SpotifyApiResult<String> {
        val ids = trackIds.map { it.substringAfterLast(':').trim() }.filter { it.isNotBlank() }.take(20)
        if (ids.isEmpty()) return SpotifyApiResult(false, message = "Keine gültige Track-ID.")
        val r = request("DELETE", "/me/tracks?ids=${URLEncoder.encode(ids.joinToString(","), "UTF-8")}")
        return if (r.ok) SpotifyApiResult(true, data = "Track(s) aus Lieblingssongs entfernt.", statusCode = r.statusCode)
        else SpotifyApiResult(false, message = r.message, statusCode = r.statusCode)
    }

    fun createPlaylist(name: String, description: String = "", isPublic: Boolean = false): SpotifyApiResult<SpotifyPlaylist> {
        val me = request("GET", "/me")
        if (!me.ok) return SpotifyApiResult(false, message = me.message, statusCode = me.statusCode)
        val userId = JSONObject(me.data.orEmpty()).optString("id", "")
        if (userId.isBlank()) return SpotifyApiResult(false, message = "Spotify User-ID nicht gefunden.")
        val body = JSONObject()
            .put("name", name.trim().ifBlank { "AndroAIAgent Playlist" })
            .put("description", description.trim())
            .put("public", isPublic)
        val r = request("POST", "/users/${URLEncoder.encode(userId, "UTF-8")}/playlists", body)
        if (!r.ok) return SpotifyApiResult(false, message = r.message, statusCode = r.statusCode)
        val o = JSONObject(r.data.orEmpty())
        return SpotifyApiResult(
            true,
            data = SpotifyPlaylist(
                id = o.optString("id", ""),
                name = o.optString("name", name),
                owner = userId,
                trackCount = 0,
                isPublic = o.optBoolean("public", isPublic),
                uri = o.optString("uri", "")
            ),
            statusCode = r.statusCode
        )
    }

    fun addTracksToPlaylist(playlistId: String, trackUris: List<String>): SpotifyApiResult<String> {
        val cleanId = playlistId.substringAfterLast(':').substringAfterLast('/').substringBefore('?').trim()
        val uris = trackUris.map { it.trim() }.filter { it.isNotBlank() }.take(50)
        if (cleanId.isBlank() || uris.isEmpty()) return SpotifyApiResult(false, message = "Playlist-ID oder Track-URIs fehlen.")
        val body = JSONObject().put("uris", JSONArray(uris))
        val r = request("POST", "/playlists/${URLEncoder.encode(cleanId, "UTF-8")}/tracks", body)
        return if (r.ok) SpotifyApiResult(true, data = "${uris.size} Track(s) zur Playlist hinzugefügt.", statusCode = r.statusCode)
        else SpotifyApiResult(false, message = r.message, statusCode = r.statusCode)
    }

    private fun deviceQuery(deviceId: String?): String =
        if (deviceId.isNullOrBlank()) "" else "?device_id=${URLEncoder.encode(deviceId.trim(), "UTF-8")}"

    private fun readStream(stream: java.io.InputStream?): String {
        if (stream == null) return ""
        return BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
    }

    private fun extractErrorMessage(raw: String): String {
        if (raw.isBlank()) return "Unbekannter Fehler"
        return runCatching {
            val obj = JSONObject(raw)
            obj.optJSONObject("error")?.optString("message")
                ?: obj.optString("error_description")
                ?: raw.take(200)
        }.getOrDefault(raw.take(200))
    }
}
