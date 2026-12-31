package de.androaiagent.app.tools

import de.androaiagent.app.android.AndroidConnectivityAdapter
import de.androaiagent.app.android.MeshtasticBleAdapter
import de.androaiagent.app.core.agent.ToolParam
import de.androaiagent.app.core.agent.ToolRegistry
import de.androaiagent.app.core.agent.ToolResult
import de.androaiagent.app.core.agent.ToolSpec
import de.androaiagent.app.core.meshtastic.MeshtasticProto
import de.androaiagent.app.core.security.ActionTier
import de.androaiagent.app.core.security.PermissionLevel

/**
 * Meshtastic BLE read/write tools (category `meshtastic`, HIGH_RISK).
 * Connects over GATT to a Meshtastic node, runs the PhoneAPI handshake
 * (want_config_id → drain fromradio until config_complete_id) and decodes
 * device info, NodeDB and mesh packets with a dependency-free protobuf codec.
 * Connecting is CONFIRM_REQUIRED / DEVICE_SYSTEM and gated by deviceControlAllowed.
 */
object MeshtasticTools {
    fun registerAll(
        registry: ToolRegistry,
        meshtastic: MeshtasticBleAdapter,
        connectivity: AndroidConnectivityAdapter,
        deviceControlAllowedProvider: () -> Boolean
    ) {
        fun gated(lang: String): ToolResult? =
            if (deviceControlAllowedProvider()) null else ToolResult(
                false,
                if (lang == "en") "Device control is disabled in settings. Enable it first."
                else "Gerätesteuerung ist in den Einstellungen deaktiviert."
            )

        fun resolveAddress(args: Map<String, Any>, lang: String): Pair<String?, ToolResult?> {
            val address = (args["address"] as? String).orEmpty().trim()
            if (address.isNotBlank()) return address to null
            val name = (args["name"] as? String).orEmpty().trim()
            if (name.isBlank()) {
                return null to ToolResult(false, if (lang == "en") "address or name required." else "Adresse oder Name erforderlich.")
            }
            val (devices, msg) = connectivity.scanNearby(4)
            if (devices.isEmpty()) return null to ToolResult(false, msg)
            val hit = devices.firstOrNull { it.name.equals(name, ignoreCase = true) }
                ?: devices.firstOrNull { MeshtasticProto.isMeshtasticName(it.name) && it.name.contains(name, ignoreCase = true) }
            return hit?.address to if (hit == null) ToolResult(false, if (lang == "en") "No Meshtastic device named '$name' found nearby." else "Kein Meshtastic-Gerät '$name' in der Nähe gefunden.") else null
        }

        registry.register(ToolSpec(
            name = "meshtastic_find", category = "meshtastic",
            permission = PermissionLevel.READ_ONLY, actionTier = ActionTier.READ_ONLY,
            descriptionDe = "Findet Meshtastic-Geräte in der Nähe (BLE-Scan, nur Namen Meshtastic_*).",
            descriptionEn = "Finds Meshtastic devices nearby (BLE scan, Meshtastic_* names only).",
            params = emptyList(),
            keywordsDe = listOf("meshtastic", "mesh", "antenne", "lora", "finden", "nähe"),
            keywordsEn = listOf("meshtastic", "mesh", "antenna", "lora", "find", "nearby"),
            handler = { _, _ ->
                val (devices, msg) = connectivity.scanNearby(5)
                val mesh = devices.filter { MeshtasticProto.isMeshtasticName(it.name) }
                if (mesh.isEmpty()) {
                    ToolResult(false, "$msg\nKeine Meshtastic-Geräte in der Nähe (Scan: ${devices.size} BLE-Geräte).")
                } else {
                    ToolResult(true, "Meshtastic-Geräte in der Nähe:\n" + mesh.joinToString("\n") {
                        "${it.name} [${it.address}] · RSSI ${it.rssi} dBm"
                    })
                }
            }
        ))

        registry.register(ToolSpec(
            name = "meshtastic_read", category = "meshtastic",
            permission = PermissionLevel.CONFIRM_REQUIRED, actionTier = ActionTier.DEVICE_SYSTEM,
            descriptionDe = "Verbindet per Bluetooth LE mit einer Meshtastic-Antenne und liest Gerätedaten, Knotendatenbank und Pakete aus (PhoneAPI-Handshake).",
            descriptionEn = "Connects via Bluetooth LE to a Meshtastic node and reads device data, NodeDB and packets (PhoneAPI handshake).",
            params = listOf(
                ToolParam("address", "string", defaultValue = "", maxLength = 17),
                ToolParam("name", "string", defaultValue = "", maxLength = 40)
            ),
            keywordsDe = listOf("meshtastic", "auslesen", "daten", "knoten", "antenne"),
            keywordsEn = listOf("meshtastic", "read", "nodes", "data", "antenna"),
            handler = { args, lang ->
                gated(lang)?.let { return@ToolSpec it }
                val (address, err) = resolveAddress(args, lang)
                if (err != null || address.isNullOrBlank()) return@ToolSpec err ?: ToolResult(false, "Keine Adresse.")
                val r = meshtastic.readDevice(address)
                if (!r.ok) return@ToolSpec ToolResult(false, r.message)
                val sb = StringBuilder()
                sb.appendLine("Meshtastic-Gerät ausgelesen: ${r.message}")
                if (r.manufacturer.isNotBlank()) sb.appendLine("Hersteller: ${r.manufacturer}")
                if (r.hardwareRevision.isNotBlank()) sb.appendLine("Hardware: ${r.hardwareRevision}")
                if (r.softwareRevision.isNotBlank()) sb.appendLine("Firmware: ${r.softwareRevision}")
                if (r.serialNumber.isNotBlank()) sb.appendLine("Seriennr.: ${r.serialNumber}")
                r.myInfo?.let { sb.appendLine("Eigenes Knoten: num=${it.myNodeNum} hw=${it.hwModel} fw=${it.firmwareVersion}") }
                sb.appendLine("Knoten in der Datenbank: ${r.nodes.size}")
                r.nodes.take(12).forEach { sb.appendLine("  • ${MeshtasticProto.formatNode(it)}") }
                if (r.nodes.size > 12) sb.appendLine("  … und ${r.nodes.size - 12} weitere")
                if (r.packets.isNotEmpty()) {
                    sb.appendLine("Pakete während Handshake: ${r.packets.size}")
                    r.packets.take(8).forEach { sb.appendLine("  • ${MeshtasticProto.formatPacket(it)}") }
                }
                ToolResult(true, sb.toString().trimEnd())
            }
        ))

        registry.register(ToolSpec(
            name = "meshtastic_list_nodes", category = "meshtastic",
            permission = PermissionLevel.CONFIRM_REQUIRED, actionTier = ActionTier.DEVICE_SYSTEM,
            descriptionDe = "Listet alle Knoten der Meshtastic-Knotendatenbank (Namen, Hops, SNR, Position, Akku) über BLE.",
            descriptionEn = "Lists all nodes in the Meshtastic NodeDB (names, hops, SNR, position, battery) over BLE.",
            params = listOf(
                ToolParam("address", "string", defaultValue = "", maxLength = 17),
                ToolParam("name", "string", defaultValue = "", maxLength = 40)
            ),
            keywordsDe = listOf("meshtastic", "knoten", "node", "datenbank", "mesh"),
            keywordsEn = listOf("meshtastic", "nodes", "node", "database", "mesh"),
            handler = { args, lang ->
                gated(lang)?.let { return@ToolSpec it }
                val (address, err) = resolveAddress(args, lang)
                if (err != null || address.isNullOrBlank()) return@ToolSpec err ?: ToolResult(false, "Keine Adresse.")
                val r = meshtastic.readDevice(address)
                if (!r.ok) return@ToolSpec ToolResult(false, r.message)
                if (r.nodes.isEmpty()) return@ToolSpec ToolResult(true, "Keine Knoten in der Datenbank (config_complete=${r.configComplete}).")
                ToolResult(true, "Knoten (${r.nodes.size}):\n" + r.nodes.joinToString("\n") { "• ${MeshtasticProto.formatNode(it)}" })
            }
        ))

        registry.register(ToolSpec(
            name = "meshtastic_send_text", category = "meshtastic",
            permission = PermissionLevel.CONFIRM_REQUIRED, actionTier = ActionTier.DEVICE_SYSTEM,
            descriptionDe = "Sendet eine Textnachricht als Broadcast über das Meshtastic-Mesh (per BLE PhoneAPI).",
            descriptionEn = "Sends a text message as a broadcast over the Meshtastic mesh (via BLE PhoneAPI).",
            params = listOf(
                ToolParam("text", "string", required = true, maxLength = 230),
                ToolParam("address", "string", defaultValue = "", maxLength = 17),
                ToolParam("name", "string", defaultValue = "", maxLength = 40),
                ToolParam("channel", "integer", defaultValue = 0, minInt = 0, maxInt = 7)
            ),
            keywordsDe = listOf("meshtastic", "nachricht", "senden", "text", "broadcast"),
            keywordsEn = listOf("meshtastic", "message", "send", "text", "broadcast"),
            handler = { args, lang ->
                gated(lang)?.let { return@ToolSpec it }
                val text = (args["text"] as? String).orEmpty()
                if (text.isBlank()) return@ToolSpec ToolResult(false, if (lang == "en") "text required." else "Text erforderlich.")
                val (address, err) = resolveAddress(args, lang)
                if (err != null || address.isNullOrBlank()) return@ToolSpec err ?: ToolResult(false, "Keine Adresse.")
                val r = meshtastic.sendText(address, text)
                ToolResult(r.ok, r.message)
            }
        ))
    }
}
