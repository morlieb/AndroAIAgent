package de.androaiagent.app

import de.androaiagent.app.core.agent.*
import de.androaiagent.app.core.security.PermissionLevel
import org.junit.Assert.*
import org.junit.Test

class RoutingRegressionTests {

    private fun registry(): ToolRegistry {
        val reg = ToolRegistry()
        fun add(name: String, cat: String, kwDe: List<String>, kwEn: List<String>) {
            reg.register(
                ToolSpec(
                    name = name, category = cat, permission = PermissionLevel.READ_ONLY,
                    descriptionDe = name, descriptionEn = name, params = emptyList(),
                    keywordsDe = kwDe, keywordsEn = kwEn,
                    handler = { _, _ -> ToolResult(true, "ok") }
                )
            )
        }
        // Mirror the real ConnectivityTools keywords
        add("connectivity_list_nearby", "connectivity",
            listOf("umgebung", "nähe", "nahe", "nah", "ble", "geräte", "geräte in der nähe", "in meiner nähe", "in der nähe"),
            listOf("nearby", "ble", "discover", "around"))
        add("connectivity_list_bluetooth", "connectivity",
            listOf("bluetooth", "gekoppelt", "kopfhörer", "geräte"), listOf("bluetooth", "bonded", "headphones", "devices"))
        add("connectivity_list_wifi", "connectivity",
            listOf("wifi", "wlan", "netze", "netzwerke", "scan"), listOf("wifi", "networks", "scan"))
        add("nextcloud_status", "nextcloud", listOf("nextcloud", "verbindung", "status", "cloud"), listOf("nextcloud", "connection", "status", "cloud"))
        add("coedit_open", "coedit", listOf("dokument", "öffnen", "lesen", "anzeigen"), listOf("document", "open", "read", "show"))
        add("android_device_status", "android", listOf("akku", "status", "gerät"), listOf("battery", "status", "device"))
        return reg
    }

    @Test
    fun nearbyQueryRoutesToConnectivity() {
        val router = ToolRouter(registry())
        assertTrue(
            "connectivity",
            "connectivity" in router.selectTopCategories("welche geräte befinden sich in meiner nähe?")
        )
        assertTrue("connectivity" in router.selectTopCategories("Was ist in meiner Umgebung?"))
        assertTrue("connectivity" in router.selectTopCategories("Zeig mir die WLAN-Netze"))
        assertTrue("connectivity" in router.selectTopCategories("Welche Bluetooth-Geräte sind gekoppelt?"))
    }

    @Test
    fun nextcloudAndCoEditQueriesRoute() {
        val router = ToolRouter(registry())
        assertTrue("nextcloud" in router.selectTopCategories("Lade meine Bilder auf die Nextcloud hoch"))
        assertTrue("coedit" in router.selectTopCategories("Bearbeite das Dokument gemeinsam mit mir"))
    }
}
