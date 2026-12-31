package de.androaiagent.app.tools

import de.androaiagent.app.android.AndroidConnectivityAdapter
import de.androaiagent.app.core.agent.ToolParam
import de.androaiagent.app.core.agent.ToolRegistry
import de.androaiagent.app.core.agent.ToolResult
import de.androaiagent.app.core.agent.ToolSpec
import de.androaiagent.app.core.connectivity.ConnectivityHelpers
import de.androaiagent.app.core.security.ActionTier
import de.androaiagent.app.core.security.PermissionLevel

/**
 * Agent-only connectivity control (category `connectivity`, HIGH_RISK):
 * Bluetooth pairing, Wi-Fi scan/connect, and nearby BLE discovery.
 * No manual UI switches exist for these — the agent is the only control surface,
 * and every action passes PolicyEngine (CONFIRM_REQUIRED / DEVICE_SYSTEM) plus
 * the `deviceControlAllowed` opt-in. Read-only listings run without confirmation.
 */
object ConnectivityTools {
    fun registerAll(
        registry: ToolRegistry,
        connectivity: AndroidConnectivityAdapter,
        deviceControlAllowedProvider: () -> Boolean
    ) {
        fun gated(lang: String): ToolResult? =
            if (deviceControlAllowedProvider()) null else ToolResult(
                false,
                if (lang == "en") "Device control is disabled in settings. Enable it first."
                else "Gerätesteuerung ist in den Einstellungen deaktiviert."
            )

        registry.register(ToolSpec(
            name = "connectivity_status", category = "connectivity",
            permission = PermissionLevel.READ_ONLY, actionTier = ActionTier.READ_ONLY,
            descriptionDe = "Zeigt Bluetooth- und Wi-Fi-Status (nur lesen).",
            descriptionEn = "Shows Bluetooth and Wi-Fi status (read-only).",
            params = emptyList(),
            keywordsDe = listOf("status", "bluetooth", "wifi", "wlan", "verbindung"),
            keywordsEn = listOf("status", "bluetooth", "wifi", "connection"),
            handler = { _, lang ->
                val (btOk, bt) = connectivity.bluetoothStatus()
                val (wifiOk, wifi) = connectivity.wifiStatus()
                ToolResult(btOk || wifiOk, "$bt\n$wifi")
            }
        ))

        registry.register(ToolSpec(
            name = "connectivity_list_bluetooth", category = "connectivity",
            permission = PermissionLevel.READ_ONLY, actionTier = ActionTier.READ_ONLY,
            descriptionDe = "Listet gekoppelte Bluetooth-Geräte (Name, Adresse, verbunden).",
            descriptionEn = "Lists bonded Bluetooth devices (name, address, connected).",
            params = emptyList(),
            keywordsDe = listOf("bluetooth", "gekoppelt", "kopfhörer", "geräte"),
            keywordsEn = listOf("bluetooth", "bonded", "headphones", "devices"),
            handler = { _, lang ->
                val (devices, msg) = connectivity.listBondedDevices()
                if (devices.isEmpty()) ToolResult(false, msg)
                else ToolResult(true, msg + "\n" + devices.joinToString("\n") {
                    "${it.name} [${it.address}] ${it.type}${if (it.bonded) " · gekoppelt" else ""}${if (it.connected) " · VERBUNDEN" else ""}"
                })
            }
        ))

        registry.register(ToolSpec(
            name = "connectivity_pair_bluetooth", category = "connectivity",
            permission = PermissionLevel.CONFIRM_REQUIRED, actionTier = ActionTier.DEVICE_SYSTEM,
            descriptionDe = "Startet die Kopplung (Pairing) mit einem Bluetooth-Gerät per Adresse. Bestätigung am Gerät nötig.",
            descriptionEn = "Starts Bluetooth pairing with a device by address. Confirmation on the device is required.",
            params = listOf(ToolParam("address", "string", required = true, maxLength = 17)),
            keywordsDe = listOf("bluetooth", "kopplung", "pairing", "verbinden"),
            keywordsEn = listOf("bluetooth", "pairing", "connect"),
            handler = { args, lang ->
                gated(lang)?.let { return@ToolSpec it }
                val (ok, msg) = connectivity.pairDevice((args["address"] as? String).orEmpty())
                ToolResult(ok, msg)
            }
        ))

        registry.register(ToolSpec(
            name = "connectivity_forget_bluetooth", category = "connectivity",
            permission = PermissionLevel.CONFIRM_REQUIRED, actionTier = ActionTier.DEVICE_SYSTEM,
            descriptionDe = "Entkoppelt (vergisst) ein Bluetooth-Gerät per Adresse (Android 13+).",
            descriptionEn = "Forgets a Bluetooth device by address (Android 13+).",
            params = listOf(ToolParam("address", "string", required = true, maxLength = 17)),
            keywordsDe = listOf("bluetooth", "entkoppeln", "vergessen", "entfernen"),
            keywordsEn = listOf("bluetooth", "forget", "unpair", "remove"),
            handler = { args, lang ->
                gated(lang)?.let { return@ToolSpec it }
                val (ok, msg) = connectivity.forgetDevice((args["address"] as? String).orEmpty())
                ToolResult(ok, msg)
            }
        ))

        registry.register(ToolSpec(
            name = "connectivity_bluetooth_toggle", category = "connectivity",
            permission = PermissionLevel.CONFIRM_REQUIRED, actionTier = ActionTier.DEVICE_SYSTEM,
            descriptionDe = "Bluetooth aus-/einschalten. Einschalten erfordert die System-Bestätigung.",
            descriptionEn = "Turn Bluetooth on/off. Enabling requires the system confirmation.",
            params = listOf(ToolParam("enabled", "boolean", required = true)),
            keywordsDe = listOf("bluetooth", "an", "aus", "einschalten", "ausschalten"),
            keywordsEn = listOf("bluetooth", "on", "off", "enable", "disable"),
            handler = { args, lang ->
                gated(lang)?.let { return@ToolSpec it }
                val (ok, msg) = connectivity.setBluetoothEnabled((args["enabled"] as? Boolean) == true)
                ToolResult(ok, msg)
            }
        ))

        registry.register(ToolSpec(
            name = "connectivity_list_wifi", category = "connectivity",
            permission = PermissionLevel.READ_ONLY, actionTier = ActionTier.READ_ONLY,
            descriptionDe = "Scannt sichtbare Wi-Fi-Netze (SSID, Signalstärke, Band, gesichert/gemerkt).",
            descriptionEn = "Scans visible Wi-Fi networks (SSID, signal, band, secured/saved).",
            params = emptyList(),
            keywordsDe = listOf("wifi", "wlan", "netze", "netzwerke", "scan"),
            keywordsEn = listOf("wifi", "networks", "scan"),
            handler = { _, _ ->
                val (nets, msg) = connectivity.listWifiNetworks()
                if (nets.isEmpty()) ToolResult(false, msg)
                else ToolResult(true, msg + "\n" + nets.joinToString("\n") {
                    "'${it.ssid}' ${ConnectivityHelpers.bandLabel(it.frequencyMhz)} · ${ConnectivityHelpers.signalLabel(it.levelDbm)}${it.levelDbm?.let { d -> " ($d dBm)" } ?: ""}${if (it.secured) " · gesichert" else " · offen"}${if (it.saved) " · gemerkt" else ""}${if (it.connected) " · VERBUNDEN" else ""}"
                })
            }
        ))

        registry.register(ToolSpec(
            name = "connectivity_connect_wifi", category = "connectivity",
            permission = PermissionLevel.CONFIRM_REQUIRED, actionTier = ActionTier.DEVICE_SYSTEM, sensitive = true,
            descriptionDe = "Fragt eine Wi-Fi-Verbindung per SSID an (System-Bestätigung nötig). Passphrase wird nie gespeichert.",
            descriptionEn = "Requests a Wi-Fi connection by SSID (system confirmation required). The passphrase is never stored.",
            params = listOf(
                ToolParam("ssid", "string", required = true, maxLength = 64),
                ToolParam("passphrase", "string", defaultValue = "", maxLength = 64)
            ),
            keywordsDe = listOf("wifi", "wlan", "verbinden", "netz"),
            keywordsEn = listOf("wifi", "connect", "network"),
            handler = { args, lang ->
                gated(lang)?.let { return@ToolSpec it }
                val (ok, msg) = connectivity.connectWifi(
                    (args["ssid"] as? String).orEmpty(),
                    (args["passphrase"] as? String).orEmpty()
                )
                ToolResult(ok, msg)
            }
        ))

        registry.register(ToolSpec(
            name = "connectivity_disconnect_wifi", category = "connectivity",
            permission = PermissionLevel.CONFIRM_REQUIRED, actionTier = ActionTier.DEVICE_SYSTEM,
            descriptionDe = "Trennt die aktuelle Wi-Fi-Verbindung.",
            descriptionEn = "Disconnects the current Wi-Fi connection.",
            params = emptyList(),
            keywordsDe = listOf("wifi", "wlan", "trennen", "abmelden"),
            keywordsEn = listOf("wifi", "disconnect"),
            handler = { _, lang ->
                gated(lang)?.let { return@ToolSpec it }
                val (ok, msg) = connectivity.disconnectWifi()
                ToolResult(ok, msg)
            }
        ))

        registry.register(ToolSpec(
            name = "connectivity_list_nearby", category = "connectivity",
            permission = PermissionLevel.READ_ONLY, actionTier = ActionTier.READ_ONLY,
            descriptionDe = "Sucht per Bluetooth-LE-Scan nach Geräten in der Nähe (Name, Adresse, Entfernungshinweis). Verbindet nicht.",
            descriptionEn = "Discovers nearby BLE devices (name, address, distance hint). Does not connect.",
            params = listOf(ToolParam("seconds", "integer", defaultValue = 4, minInt = 2, maxInt = 10)),
            keywordsDe = listOf("umgebung", "nähe", "nahe", "nah", "ble", "geräte", "geräte in der nähe", "in meiner nähe", "in der nähe"),
            keywordsEn = listOf("nearby", "ble", "discover", "around"),
            handler = { args, _ ->
                val (devices, msg) = connectivity.scanNearby((args["seconds"] as? Int) ?: 4)
                if (devices.isEmpty()) ToolResult(false, msg)
                else ToolResult(true, msg + "\n" + devices.joinToString("\n") {
                    "${it.name} [${it.address}] · ${ConnectivityHelpers.distanceHint(it.rssi)} (${it.rssi} dBm)"
                })
            }
        ))
    }
}
