package de.androaiagent.app

import de.androaiagent.app.core.agent.CalendarAccountInfo
import de.androaiagent.app.core.agent.CalendarHelpers
import de.androaiagent.app.core.agent.HybridDispatcher
import de.androaiagent.app.core.agent.SimpleEvent
import de.androaiagent.app.core.agent.ToolParam
import de.androaiagent.app.core.agent.ToolRegistry
import de.androaiagent.app.core.agent.ToolResult
import de.androaiagent.app.core.agent.ToolRouter
import de.androaiagent.app.core.agent.ToolSpec
import de.androaiagent.app.core.security.ActionTier
import de.androaiagent.app.core.security.ApprovalTier
import de.androaiagent.app.core.security.PermissionLevel
import de.androaiagent.app.core.security.PolicyEngine
import de.androaiagent.app.core.voice.SpeechTextSanitizer
import de.androaiagent.app.data.MediaVisualClassifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeatureSuiteV34Tests {

    private fun dummyTool(
        name: String,
        category: String,
        keywordsDe: List<String> = emptyList(),
        keywordsEn: List<String> = emptyList()
    ): ToolSpec = ToolSpec(
        name = name,
        category = category,
        permission = PermissionLevel.READ_ONLY,
        descriptionDe = name,
        descriptionEn = name,
        params = emptyList(),
        keywordsDe = keywordsDe,
        keywordsEn = keywordsEn,
        handler = { _, _ -> ToolResult(true, "ok") }
    )

    @Test
    fun mediaDeleteFiveLayerBarrierHoldsAcrossAllApprovalTiers() {
        val trashTool = ToolSpec(
            name = "gallery_request_trash_media",
            category = "gallery",
            permission = PermissionLevel.CONFIRM_REQUIRED,
            actionTier = ActionTier.SENSITIVE_EXTERNAL,
            sensitive = true,
            neverAutoApprove = true,
            requiresDoubleConfirmation = true,
            requireBiometric = true,
            isMediaDestructive = true,
            descriptionDe = "Trash guard",
            descriptionEn = "Trash guard",
            params = listOf(
                ToolParam("media_ids", "string", required = true),
                ToolParam("reason", "string", required = true)
            ),
            keywordsDe = listOf("lösche", "papierkorb", "foto"),
            keywordsEn = listOf("delete", "trash", "photo"),
            handler = { _, _ -> ToolResult(true, "ok") }
        )
        val args = mapOf("media_ids" to "1,2", "reason" to "Duplikat")

        // Layer 1: locked by default on every tier (even FULL & UNRESTRICTED)
        for (tier in ApprovalTier.entries) {
            val policy = PolicyEngine(approvalTier = tier, allowMediaDelete = false)
            val v = policy.evaluate(trashTool, trashTool.name, args, tainted = false, lang = "de")
            assertFalse("Must block when locked on $tier", v.allowed)
            assertEquals("FORBIDDEN_MEDIA_PROTECTED", v.decisionCode)
        }

        // Layer 2: tainted context hard-blocks deletion even on UNRESTRICTED
        for (tier in ApprovalTier.entries) {
            val policy = PolicyEngine(approvalTier = tier, allowMediaDelete = true)
            val v = policy.evaluate(trashTool, trashTool.name, args, tainted = true, lang = "de")
            assertFalse("Must block when tainted on $tier", v.allowed)
            assertEquals("DENIED_TAINTED_DESTRUCTIVE", v.decisionCode)
        }

        // Layer 3 & 4: unlocked & clean -> STILL requires HITL + double confirmation + biometric on ALL tiers
        for (tier in ApprovalTier.entries) {
            val policy = PolicyEngine(approvalTier = tier, allowMediaDelete = true)
            val v = policy.evaluate(trashTool, trashTool.name, args, tainted = false, lang = "de")
            assertTrue("Must allow interactive request on $tier", v.allowed)
            assertTrue("Never auto-approve on $tier", v.requiresConfirmation)
            assertTrue("Double confirm required on $tier", v.requiresDoubleConfirmation)
            assertTrue("Biometric required on $tier", v.requireBiometric)
            assertEquals("HITL_DESTRUCTIVE_GUARD", v.decisionCode)
        }
    }

    @Test
    fun mediaAndGoogleMapsFastPathsWorkAndRespectQuestionGuard() {
        val ytSearch = HybridDispatcher.match("Suche LoFi Beats auf YouTube", "de")
        assertNotNull(ytSearch)
        assertEquals("media_search_youtube", ytSearch?.toolName)
        assertEquals("LoFi Beats", ytSearch?.args?.get("query"))
        assertEquals("youtube", ytSearch?.args?.get("target"))
        assertEquals(false, ytSearch?.args?.get("autoplay"))

        val ytmPlay = HybridDispatcher.match("Spiele Daft Punk auf YouTube Music", "de")
        assertNotNull(ytmPlay)
        assertEquals("media_search_youtube", ytmPlay?.toolName)
        assertEquals("youtube_music", ytmPlay?.args?.get("target"))
        assertEquals(true, ytmPlay?.args?.get("autoplay"))

        val spotPlay = HybridDispatcher.match("Spiele Bohemian Rhapsody auf Spotify", "de")
        assertNotNull(spotPlay)
        assertEquals("media_search_spotify", spotPlay?.toolName)
        assertEquals("Bohemian Rhapsody", spotPlay?.args?.get("query"))
        assertEquals(true, spotPlay?.args?.get("autoplay"))

        val spotSearch = HybridDispatcher.match("Suche Techno auf Spotify", "de")
        assertNotNull(spotSearch)
        assertEquals("media_search_spotify", spotSearch?.toolName)
        assertEquals(false, spotSearch?.args?.get("autoplay"))

        val pause = HybridDispatcher.match("Musik pausieren", "de")
        assertEquals("media_control", pause?.toolName)
        assertEquals("pause", pause?.args?.get("command"))

        val next = HybridDispatcher.match("Nächster Song", "de")
        assertEquals("media_control", next?.toolName)
        assertEquals("next", next?.args?.get("command"))

        val np = HybridDispatcher.match("Was läuft gerade?", "de")
        assertEquals("media_now_playing", np?.toolName)

        val nav = HybridDispatcher.match("Navigiere nach Berlin Hauptbahnhof", "de")
        assertNotNull(nav)
        assertEquals("open_google_service", nav?.toolName)
        assertEquals("maps_navigate", nav?.args?.get("service"))
        assertEquals("Berlin Hauptbahnhof", nav?.args?.get("query"))

        // Question guards must skip Fast-Path
        assertNull(HybridDispatcher.match("Wie funktioniert Spotify?", "de"))
        assertNull(HybridDispatcher.match("Warum ist YouTube langsam?", "de"))
    }

    @Test
    fun toolRouterSelectsMediaGalleryCalendarAndGoogleServices() {
        val reg = ToolRegistry().apply {
            register(dummyTool("media_search_spotify", "media", listOf("spotify", "song"), listOf("spotify")))
            register(dummyTool("gallery_scan_index", "gallery", listOf("fotos", "exif", "duplikat", "album"), listOf("gallery")))
            register(dummyTool("list_calendars", "calendar", listOf("google", "kalender", "termin"), listOf("calendar")))
            register(dummyTool("open_google_service", "android", listOf("maps", "keep", "drive"), listOf("maps")))
            register(dummyTool("set_flashlight", "device", listOf("taschenlampe"), listOf("torch")))
        }
        val router = ToolRouter(reg)

        assertTrue("media" in router.selectTopCategories("Spiele Musik auf Spotify und pausiere später"))
        assertTrue("media" in router.selectTopCategories("YouTube Video Pause"))
        assertTrue("gallery" in router.selectTopCategories("Sortiere meine Fotos nach EXIF und finde Duplikate im Album"))
        assertTrue("gallery" in router.selectTopCategories("Verschiebe unscharfe Bilder in den Papierkorb"))
        assertTrue("calendar" in router.selectTopCategories("Zeige meinen wiederholenden Termin im Google Kalender"))
        assertTrue("android" in router.selectTopCategories("Öffne Google Maps Route und Google Keep"))
    }

    @Test
    fun mediaVisualClassifierHashGpsSanitizeAndCategories() {
        // Gradient descending left-to-right -> all bits set; ascending -> all bits 0
        val desc = FloatArray(72) { idx -> (9 - (idx % 9)).toFloat() }
        val asc = FloatArray(72) { idx -> (idx % 9).toFloat() }
        val hDesc = MediaVisualClassifier.computeDHashFromLuma(desc)
        val hAsc = MediaVisualClassifier.computeDHashFromLuma(asc)
        assertEquals(16, hDesc.length)
        assertEquals(16, hAsc.length)
        assertEquals(0, MediaVisualClassifier.hammingDistanceHex(hDesc, hDesc))
        assertEquals(64, MediaVisualClassifier.hammingDistanceHex(hDesc, hAsc))

        // ISO-6709 GPS parsing
        val muc = MediaVisualClassifier.parseIso6709Location("+48.1351+011.5820/")
        assertNotNull(muc)
        assertEquals(48.1351, muc!!.first, 0.0001)
        assertEquals(11.5820, muc.second, 0.0001)
        assertNull(MediaVisualClassifier.parseIso6709Location("+00.0000+000.0000/"))
        assertNull(MediaVisualClassifier.parseIso6709Location("invalid"))

        // Album sanitization
        val safe = MediaVisualClassifier.sanitizeAlbumName("../Urlaub:2026/A*B?")
        assertFalse(safe.contains(".."))
        assertFalse(safe.contains("/"))
        assertFalse(safe.contains(":"))
        assertFalse(safe.contains("*"))
        assertFalse(safe.contains("?"))
        assertEquals("Sortiert", MediaVisualClassifier.sanitizeAlbumName("   /:*   "))

        // Offline visual heuristic classification
        val (shotCat, shotTags) = MediaVisualClassifier.classifyFromFeatures(
            isVideo = false, bucketName = "Screenshots", mimeType = "image/png",
            width = 1220, height = 2712, faceCount = 0,
            avgLuma = 0.5f, highLumaRatio = 0.2f, avgSat = 0.2f,
            skyBlueRatio = 0f, greenRatio = 0f, warmRatio = 0f, sharpness = 100.0
        )
        assertEquals("Screenshots", shotCat)
        assertTrue("screenshot" in shotTags)

        val (faceCat, faceTags) = MediaVisualClassifier.classifyFromFeatures(
            isVideo = false, bucketName = "Camera", mimeType = "image/jpeg",
            width = 4000, height = 3000, faceCount = 2,
            avgLuma = 0.5f, highLumaRatio = 0.1f, avgSat = 0.3f,
            skyBlueRatio = 0.05f, greenRatio = 0.05f, warmRatio = 0.1f, sharpness = 120.0
        )
        assertEquals("Personen & Porträts", faceCat)
        assertTrue("gruppe" in faceTags)

        val (vidCat, vidTags) = MediaVisualClassifier.classifyFromFeatures(
            isVideo = true, bucketName = "Camera", mimeType = "video/mp4",
            width = 1920, height = 1080, faceCount = 0,
            avgLuma = 0.5f, highLumaRatio = 0.1f, avgSat = 0.3f,
            skyBlueRatio = 0f, greenRatio = 0f, warmRatio = 0f, sharpness = 0.0
        )
        assertEquals("Videos", vidCat)
        assertTrue("video" in vidTags)
    }

    @Test
    fun speechTextSanitizerCleansChunksAndDetectsStopPhrases() {
        val raw = """
            <think>Interner Gedanke</think>
            # Übersicht
            Hallo **Welt**, siehe [Doku](https://example.com/docs) oder https://raw.example.org/a.
            ```kotlin
            val secret = 42
            ```
        """.trimIndent()

        val deClean = SpeechTextSanitizer.cleanForSpeech(raw, "de")
        assertFalse(deClean.contains("Interner Gedanke"))
        assertFalse(deClean.contains("val secret"))
        assertFalse(deClean.contains("**"))
        assertFalse(deClean.contains("#"))
        assertFalse(deClean.contains("https://"))
        assertTrue(deClean.contains("Doku"))
        assertTrue(deClean.contains("Link"))
        assertTrue(deClean.contains("Code-Block übersprungen"))

        val enClean = SpeechTextSanitizer.cleanForSpeech(raw, "en")
        assertTrue(enClean.contains("Code block omitted"))

        val longText = "Erster Satz mit Inhalt. Zweiter Satz mit weiteren Details. Dritter Satz schließt sauber ab. Vierter Satz prüft das Chunk-Limit."
        val chunks = SpeechTextSanitizer.splitIntoChunks(longText, maxChunkChars = 60)
        assertTrue(chunks.size >= 2)
        assertTrue(chunks.all { it.length <= 60 })
        assertEquals(longText, chunks.joinToString(" "))

        assertTrue(SpeechTextSanitizer.isVoiceStopPhrase("Stopp"))
        assertTrue(SpeechTextSanitizer.isVoiceStopPhrase("Bitte vorlesen stoppen"))
        assertTrue(SpeechTextSanitizer.isVoiceStopPhrase("stop speaking"))
        assertTrue(SpeechTextSanitizer.isVoiceStopPhrase("Ruhe!"))
        assertFalse(SpeechTextSanitizer.isVoiceStopPhrase("Spiele Musik auf Spotify"))
    }

    @Test
    fun calendarHelpersPrioritizesGoogleAndDeduplicates() {
        assertEquals("google", CalendarHelpers.classifyProvider("com.google"))
        assertEquals("exchange", CalendarHelpers.classifyProvider("com.microsoft.office.outlook"))
        assertEquals("caldav", CalendarHelpers.classifyProvider("bitfire.at.bitdroid.davx5.caldav"))
        assertEquals("local", CalendarHelpers.classifyProvider("local"))

        val roGoogle = CalendarAccountInfo(1L, "Feiertage", "de@group.calendar.google.com", "com.google", "google", writable = false, isPrimary = true, visible = true)
        val localCal = CalendarAccountInfo(2L, "Lokal", "local", "local", "local", writable = true, isPrimary = false, visible = true)
        val davCal = CalendarAccountInfo(3L, "Arbeit", "work@dav", "caldav", "caldav", writable = true, isPrimary = false, visible = true)
        val googleSecondary = CalendarAccountInfo(4L, "Familie", "user@gmail.com", "com.google", "google", writable = true, isPrimary = false, visible = true)
        val googleMatchName = CalendarAccountInfo(5L, "user@gmail.com", "user@gmail.com", "com.google", "google", writable = true, isPrimary = false, visible = true)
        val googlePrimary = CalendarAccountInfo(6L, "Hauptkalender", "user@gmail.com", "com.google", "google", writable = true, isPrimary = true, visible = true)

        val list = listOf(roGoogle, localCal, davCal, googleSecondary, googleMatchName, googlePrimary)
        assertEquals(6L, CalendarHelpers.pickPreferredCalendar(list)?.id)
        assertEquals(5L, CalendarHelpers.pickPreferredCalendar(list.filter { it.id != 6L })?.id)
        assertEquals(4L, CalendarHelpers.pickPreferredCalendar(list.filter { it.id !in setOf(5L, 6L) })?.id)
        assertEquals(3L, CalendarHelpers.pickPreferredCalendar(listOf(roGoogle, localCal, davCal))?.id)
        assertEquals(2L, CalendarHelpers.pickPreferredCalendar(listOf(roGoogle, localCal), savedDefaultId = 2L)?.id)
        assertEquals(3L, CalendarHelpers.pickPreferredCalendar(list, explicitId = 3L, savedDefaultId = 2L)?.id)
        // Read-only explicit calendar must be ignored
        assertEquals(6L, CalendarHelpers.pickPreferredCalendar(list, explicitId = 1L)?.id)

        // Deduplication prefers synced over local duplicate with identical title + start minute
        val localEvents = listOf(
            SimpleEvent("l1", "Standup", "2026-12-31T09:00", "2026-12-31T09:30", source = "local"),
            SimpleEvent("l2", "Zahnarzt", "2026-12-31T14:00", "2026-12-31T15:00", source = "local")
        )
        val syncedEvents = listOf(
            SimpleEvent("android-99", "  standup ", "2026-12-31 09:00:00", "2026-12-31 09:30:00", source = "android:google"),
            SimpleEvent("android-100", "Abendessen", "2026-12-31T19:00", "2026-12-31T20:30", source = "android:google")
        )
        val merged = CalendarHelpers.deduplicateEvents(localEvents, syncedEvents)
        assertEquals(3, merged.size)
        assertEquals("android-99", merged[0].id)
        assertEquals("l2", merged[1].id)
        assertEquals("android-100", merged[2].id)
    }

    @Test
    fun cloudMaxTokensIsUnlimitedWhenZero() {
        val cloudPayload = de.androaiagent.app.core.network.OpenAiCompatClient.buildChatPayload(
            url = "https://openrouter.ai/api/v1/chat/completions",
            modelId = "nvidia/nemotron-3.5-super-vl",
            messages = listOf("user" to "Hi"),
            maxTokens = 0,
            temperature = 0.1,
            stop = emptyList(),
            responseFormat = null,
            enableThinking = true,
            stream = true
        )
        assertFalse(cloudPayload.has("max_tokens"))

        val localPayload = de.androaiagent.app.core.network.OpenAiCompatClient.buildChatPayload(
            url = "http://127.0.0.1:8080/v1/chat/completions",
            modelId = "local",
            messages = listOf("user" to "Hi"),
            maxTokens = 8192,
            temperature = 0.1,
            stop = emptyList(),
            responseFormat = null,
            enableThinking = false,
            stream = true
        )
        assertEquals(2048, localPayload.getInt("max_tokens"))
    }
}
