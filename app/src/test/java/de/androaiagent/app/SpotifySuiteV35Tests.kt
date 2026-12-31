package de.androaiagent.app

import de.androaiagent.app.core.spotify.SpotifyApiClient
import de.androaiagent.app.core.spotify.SpotifyTokens
import org.junit.Assert.*
import org.junit.Test

class SpotifySuiteV35Tests {

    @Test
    fun pkceChallengeAndTokenExpiryWorkCorrectly() {
        val v1 = SpotifyApiClient.generateCodeVerifier()
        val v2 = SpotifyApiClient.generateCodeVerifier()
        assertTrue(v1.length in 43..128)
        assertNotEquals(v1, v2)

        val c1 = SpotifyApiClient.generateCodeChallenge(v1)
        val c1Again = SpotifyApiClient.generateCodeChallenge(v1)
        assertEquals(c1, c1Again)
        assertFalse(c1.contains('='))
        assertFalse(c1.contains('+'))
        assertFalse(c1.contains('/'))

        val now = 1_000_000L
        assertTrue(SpotifyTokens("", "r", now + 3600_000L).isExpired(now))
        assertTrue(SpotifyTokens("a", "r", now + 30_000L).isExpired(now))
        assertFalse(SpotifyTokens("a", "r", now + 120_000L).isExpired(now))
    }

    @Test
    fun spotifyJsonParsersHandleDevicesPlaylistsTracksAndPlayback() {
        val devicesJson = """
            {"devices":[
              {"id":"dev1","name":"Xiaomi 14T Pro","type":"Smartphone","is_active":true,"is_restricted":false,"volume_percent":65},
              {"id":"dev2","name":"Wohnzimmer Echo","type":"Speaker","is_active":false,"is_restricted":false,"volume_percent":40}
            ]}
        """.trimIndent()
        val devices = SpotifyApiClient.parseDevicesJson(devicesJson)
        assertEquals(2, devices.size)
        assertEquals("Xiaomi 14T Pro", devices[0].name)
        assertTrue(devices[0].isActive)
        assertEquals(40, devices[1].volumePercent)

        val playlistsJson = """
            {"items":[
              {"id":"pl1","name":"Gym Beats","owner":{"display_name":"morlieb"},"tracks":{"total":42},"public":false,"uri":"spotify:playlist:pl1"}
            ]}
        """.trimIndent()
        val playlists = SpotifyApiClient.parsePlaylistsJson(playlistsJson)
        assertEquals(1, playlists.size)
        assertEquals("Gym Beats", playlists[0].name)
        assertEquals(42, playlists[0].trackCount)
        assertEquals("spotify:playlist:pl1", playlists[0].uri)

        val tracksJson = """
            {"items":[
              {"track":{"id":"tr1","name":"Midnight City","artists":[{"name":"M83"}],"album":{"name":"Hurry Up"},"duration_ms":243000,"uri":"spotify:track:tr1"}}
            ]}
        """.trimIndent()
        val tracks = SpotifyApiClient.parseTracksWrapperList(tracksJson)
        assertEquals(1, tracks.size)
        assertEquals("Midnight City", tracks[0].name)
        assertEquals("M83", tracks[0].artists)
        assertEquals("spotify:track:tr1", tracks[0].uri)

        val pbJson = """
            {
              "is_playing": true,
              "progress_ms": 12000,
              "shuffle_state": true,
              "repeat_state": "context",
              "device": {"id":"dev2","name":"Wohnzimmer Echo","type":"Speaker","is_active":true,"is_restricted":false,"volume_percent":55},
              "item": {"id":"tr1","name":"Midnight City","artists":[{"name":"M83"}],"album":{"name":"Hurry Up"},"duration_ms":243000,"uri":"spotify:track:tr1"},
              "context": {"type":"playlist","uri":"spotify:playlist:pl1"}
            }
        """.trimIndent()
        val pb = SpotifyApiClient.parsePlaybackStateJson(pbJson)
        assertNotNull(pb)
        assertTrue(pb!!.isPlaying)
        assertTrue(pb.shuffleState)
        assertEquals("context", pb.repeatState)
        assertEquals("Wohnzimmer Echo", pb.device?.name)
        assertEquals("Midnight City", pb.track?.name)
    }
}
