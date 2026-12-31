package de.androaiagent.app

import de.androaiagent.app.android.AgentAccessibilityService
import de.androaiagent.app.core.screen.ScreenNode
import de.androaiagent.app.core.screen.ScreenSafety
import de.androaiagent.app.core.screen.ScreenSnapshot
import org.junit.Assert.*
import org.junit.Test

class ScreenSafetyTests {

    @Test
    fun sensitivePackagesAreBlocked() {
        assertTrue(ScreenSafety.isSensitivePackage("com.deutschebank.dbpim"))
        assertTrue(ScreenSafety.isSensitivePackage("com.google.android.apps.authenticator2"))
        assertTrue(ScreenSafety.isSensitivePackage("com.bitwarden.bitwarden"))
        assertTrue(ScreenSafety.isSensitivePackage("de.n26.app"))
        assertFalse(ScreenSafety.isSensitivePackage("com.google.android.youtube"))
        assertFalse(ScreenSafety.isSensitivePackage("de.androaiagent.app"))
        assertFalse(ScreenSafety.isSensitivePackage("com.spotify.music"))
    }

    @Test
    fun snapshotFormatting() {
        val snap = ScreenSnapshot(
            packageName = "com.example.app",
            nodes = listOf(
                ScreenNode(text = "Absenden", x = 540, y = 1800, width = 300, height = 80, clickable = true),
                ScreenNode(contentDescription = "Zurück", x = 40, y = 100, width = 48, height = 48, clickable = true)
            )
        )
        val out = ScreenSafety.formatSnapshot(snap)
        assertTrue(out.contains("App: com.example.app"))
        assertTrue(out.contains("Absenden"))
        assertTrue(out.contains("(540,1800)"))
        assertTrue(out.contains("Zurück"))
    }

    @Test
    fun nodeFormattingFallsBackToClassName() {
        val node = ScreenNode(className = "android.widget.Button", x = 1, y = 2, width = 10, height = 10)
        assertTrue(ScreenSafety.formatNode(node).contains("Button"))
    }

    // --- Accessibility enable-detection (regression for the absolute-class bug) ---

    @Test
    fun serviceEnabledDetectsAbsoluteClassForm() {
        // Android stores the absolute class name in ENABLED_ACCESSIBILITY_SERVICES.
        val stored = "com.other/app:de.androaiagent.app.debug/de.androaiagent.app.debug.android.AgentAccessibilityService"
        assertTrue(AgentAccessibilityService.isServiceEnabled(stored, "de.androaiagent.app.debug"))
        // Relative form also recognised.
        assertTrue(AgentAccessibilityService.isServiceEnabled(
            "de.androaiagent.app.debug/.android.AgentAccessibilityService", "de.androaiagent.app.debug"))
        // Wrong package or disabled list must not match.
        assertFalse(AgentAccessibilityService.isServiceEnabled(
            "de.androaiagent.app/de.androaiagent.app.android.AgentAccessibilityService", "de.androaiagent.app.debug"))
        assertFalse(AgentAccessibilityService.isServiceEnabled("", "de.androaiagent.app.debug"))
        assertFalse(AgentAccessibilityService.isServiceEnabled("com.other/.SomeService", "de.androaiagent.app.debug"))
    }
}
