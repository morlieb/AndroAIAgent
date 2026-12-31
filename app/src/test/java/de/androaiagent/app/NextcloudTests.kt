package de.androaiagent.app

import de.androaiagent.app.core.nextcloud.NextcloudPaths
import de.androaiagent.app.data.MediaCatalogItem
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream

class NextcloudTests {

    private fun item(
        dateTakenMs: Long = 1_767_225_600_000L, // 2026-01-01T00:00:00Z
        category: String = "Natur",
        customAlbum: String = ""
    ) = MediaCatalogItem(
        mediaId = 42L,
        contentUri = "content://media/external/images/42",
        mediaType = "image",
        displayName = "IMG_20260101_120000.jpg",
        mimeType = "image/jpeg",
        sizeBytes = 123_456L,
        width = 4032,
        height = 3024,
        dateTakenMs = dateTakenMs,
        cameraModel = "Xiaomi 14T Pro",
        gpsLat = 48.14,
        gpsLon = 11.58,
        locationLabel = "München",
        faceCount = 2,
        sharpness = 88.5,
        dhash = "deadbeefcafe",
        category = category,
        tags = "landscape, sun",
        aiSummary = "Bergsee bei Sonnenaufgang",
        customAlbum = customAlbum,
        visionAnalyzed = true
    )

    @Test
    fun testRemoteFolderSorting() {
        assertEquals("AndroAIAgent/2026/01/Natur", NextcloudPaths.remoteFolder("AndroAIAgent", item(), "category", 1_767_225_600_000L))
        assertEquals("AndroAIAgent/2026/01/Urlaub", NextcloudPaths.remoteFolder("AndroAIAgent", item(customAlbum = "Urlaub"), "album", 1_767_225_600_000L))
        assertEquals("AndroAIAgent/2026/01/unclassified", NextcloudPaths.remoteFolder("AndroAIAgent", item(category = "", customAlbum = ""), "category", 1_767_225_600_000L))
        assertTrue(NextcloudPaths.remoteFolder(" /Bilder/ ", item(), "date", 1_767_225_600_000L).startsWith("Bilder/2026/01/all"))
    }

    @Test
    fun testRecognizableFilename() {
        val name = NextcloudPaths.recognizableFilename(item(), "abcdef0123456789")
        assertTrue(name.contains("IMG_20260101_120000"))
        assertTrue(name.endsWith("_abcdef01.jpg"))
        assertTrue(NextcloudPaths.recognizableFilename(item(), "").endsWith("_2a.jpg"))
    }

    @Test
    fun testSidecarJsonContainsAnalysisData() {
        val json = NextcloudPaths.sidecarJson(item(), "AndroAIAgent/2026/01/Natur/x.jpg", "abcdef0123456789", 123_456L, 1_700_000_000_000L)
        val obj = JSONObject(json)
        assertEquals("abcdef0123456789", obj.getString("md5"))
        assertEquals(123_456L, obj.getLong("size_bytes"))
        assertEquals("Natur", obj.getString("category"))
        assertEquals("Bergsee bei Sonnenaufgang", obj.getString("ai_summary"))
        assertEquals(2, obj.getInt("face_count"))
        assertEquals(48.14, obj.getDouble("gps_lat"), 1e-9)
        assertEquals("deadbeefcafe", obj.getString("dhash"))
        assertEquals(4032, obj.getInt("width"))
    }

    @Test
    fun testMd5Hex() {
        assertEquals("5d41402abc4b2a76b9719d911017c592", NextcloudPaths.md5Hex(ByteArrayInputStream("hello".toByteArray())))
    }

    @Test
    fun testDavUrlEncoding() {
        val url = NextcloudPaths.davUrl("https://nc.example.com/", "müller", "AndroAIAgent/2026/01/Meine Fotos/a b.jpg")
        assertTrue(url.startsWith("https://nc.example.com/remote.php/dav/files/"))
        assertFalse(url.contains(" "))
        assertTrue(url.contains("Meine%20Fotos"))
    }

    @Test
    fun testParsePropfind() {
        val xml = """<?xml version="1.0" encoding="utf-8"?>
<d:multistatus xmlns:d="DAV:">
  <d:response>
    <d:href>/remote.php/dav/files/user/AndroAIAgent/</d:href>
    <d:propstat><d:prop><d:displayname>AndroAIAgent</d:displayname><d:resourcetype><d:collection/></d:resourcetype></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat>
  </d:response>
  <d:response>
    <d:href>/remote.php/dav/files/user/AndroAIAgent/2026/</d:href>
    <d:propstat><d:prop><d:displayname>2026</d:displayname><d:resourcetype><d:collection/></d:resourcetype><d:getcontentlength>0</d:getcontentlength></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat>
  </d:response>
  <d:response>
    <d:href>/remote.php/dav/files/user/AndroAIAgent/photo.jpg</d:href>
    <d:propstat><d:prop><d:displayname>photo.jpg</d:displayname><d:resourcetype/><d:getcontentlength>123456</d:getcontentlength></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat>
  </d:response>
</d:multistatus>"""
        val entries = NextcloudPaths.parsePropfind(xml)
        assertEquals(3, entries.size)
        assertTrue(entries[0].isCollection)
        assertFalse(entries[2].isCollection)
        assertEquals(123_456L, entries[2].contentLength)
        assertEquals("photo.jpg", entries[2].displayName)
        assertEquals("AndroAIAgent/2026", NextcloudPaths.hrefToRemotePath(entries[1].href, "https://nc.example.com", "user"))
    }

    @Test
    fun testUrlValidation() {
        assertTrue(NextcloudPaths.isValidServerUrl("https://nc.example.com"))
        assertFalse(NextcloudPaths.isValidServerUrl("nc.example.com"))
        assertFalse(NextcloudPaths.isValidServerUrl("ftp://nc.example.com"))
    }
}
