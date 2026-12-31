package de.androaiagent.app

import de.androaiagent.app.core.connectivity.ConnectivityHelpers
import de.androaiagent.app.core.connectivity.WifiNetworkInfo
import de.androaiagent.app.core.documents.DocumentEditor
import org.junit.Assert.*
import org.junit.Test

class CoEditAndConnectivityTests {

    @Test
    fun testDocumentEditorAppendAndInsert() {
        assertEquals("Hallo\n", DocumentEditor.append("", "Hallo"))
        assertEquals("# Titel\n\nAbsatz eins.\n\nAbsatz zwei.\n", DocumentEditor.append("# Titel\n\nAbsatz eins.\n", "Absatz zwei."))
        assertEquals("AB", DocumentEditor.insertAt("AB", 1, ""))
        assertEquals("A\nX\nB", DocumentEditor.insertAt("AB", 1, "X"))
        assertEquals("AB\nX", DocumentEditor.insertAt("AB", 99, "X")) // clamped to end
    }

    @Test
    fun testDocumentEditorInsertAfterHeading() {
        val doc = "# Intro\n\nText.\n\n## Details\n\nMehr.\n"
        val out = DocumentEditor.insertAfterHeading(doc, "Details", "Neuer Punkt")
        assertNotNull(out)
        assertTrue(out!!.contains("## Details\n\nNeuer Punkt"))
        assertNull(DocumentEditor.insertAfterHeading(doc, "Nicht da", "x"))
    }

    @Test
    fun testDocumentEditorReplaceAndDelete() {
        assertEquals("Hallo Welt", DocumentEditor.replaceFirst("Hallo du", "du", "Welt"))
        assertNull(DocumentEditor.replaceFirst("Hallo du", "nix", "Welt"))
        assertEquals("Zeile1\nZeile4\n", DocumentEditor.deleteLines("Zeile1\nZeile2\nZeile3\nZeile4\n", 2, 3))
        assertEquals("Zeile1\nZeile2\nZeile3\nZeile4\n", DocumentEditor.deleteLines("Zeile1\nZeile2\nZeile3\nZeile4\n", 9, 12))
    }

    @Test
    fun testDocumentEditorStatsOutlineFormat() {
        val doc = "# Titel\n\nAbsatz mit vier Worten.\n\n## Unter\n\n- Punkt\n"
        val st = DocumentEditor.stats(doc)
        assertEquals(2, st.headings)
        assertEquals(4, st.paragraphs) // headings count as blocks in the split
        assertEquals("Titel", DocumentEditor.outline(doc).first().title)
        assertEquals(1, DocumentEditor.outline(doc).first().level)
        assertTrue(DocumentEditor.formatLine("# Alt", 1, "h2").startsWith("## "))
        assertTrue(DocumentEditor.formatLine("Text", 1, "bold").startsWith("**Text**"))
    }

    @Test
    fun testDocumentEditorDiff() {
        val diff = DocumentEditor.diff("A\nB\nC\n", "A\nX\nC\n")
        assertEquals(1, diff.count { it is DocumentEditor.DiffLine.Added })
        assertEquals(1, diff.count { it is DocumentEditor.DiffLine.Removed })
        assertEquals(2, diff.count { it is DocumentEditor.DiffLine.Same })
        assertTrue(DocumentEditor.formatDiff(diff).contains("+ X"))
        assertTrue(DocumentEditor.formatDiff(diff).contains("- B"))
    }

    @Test
    fun testConnectivityHelpers() {
        assertEquals("MeinWLAN", ConnectivityHelpers.cleanSsid("\"MeinWLAN\""))
        assertEquals("", ConnectivityHelpers.cleanSsid("<unknown ssid>"))
        assertEquals("excellent", ConnectivityHelpers.signalLabel(-45))
        assertEquals("weak", ConnectivityHelpers.signalLabel(-80))
        assertEquals("unbekannt", ConnectivityHelpers.signalLabel(null))
        assertEquals("5 GHz", ConnectivityHelpers.bandLabel(5180))
        assertEquals("2.4 GHz", ConnectivityHelpers.bandLabel(2437))
        val nets = listOf(
            WifiNetworkInfo("B", levelDbm = -80),
            WifiNetworkInfo("A", levelDbm = -50),
            WifiNetworkInfo("A", bssid = "x", levelDbm = -60),
            WifiNetworkInfo("", levelDbm = -40)
        )
        val sorted = ConnectivityHelpers.sortedWifi(nets)
        assertEquals(2, sorted.size)
        assertEquals("A", sorted.first().ssid)
        val best = ConnectivityHelpers.bestMatch("kopf", listOf("Kopfhörer", "Lautsprecher")) { listOf(it) }
        assertEquals("Kopfhörer", best)
        assertEquals("nah", ConnectivityHelpers.distanceHint(-55))
    }
}
