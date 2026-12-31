package de.androaiagent.app.core.connectivity

/**
 * Pure, Android-free models & helpers for the agent-only connectivity layer
 * (Bluetooth, Wi-Fi, nearby devices). The Android adapter maps platform APIs
 * into these models; all matching/formatting rules are unit-testable here.
 */

data class BluetoothDeviceInfo(
    val name: String,
    val address: String,
    val bonded: Boolean,
    val connected: Boolean,
    val type: String = "unknown"
)

data class WifiNetworkInfo(
    val ssid: String,
    val bssid: String = "",
    val levelDbm: Int? = null,
    val frequencyMhz: Int? = null,
    val secured: Boolean = false,
    val saved: Boolean = false,
    val connected: Boolean = false
)

data class NearbyDeviceInfo(
    val name: String,
    val address: String,
    val rssi: Int,
    val kind: String = "BLE"
)

object ConnectivityHelpers {

    /** Strip the surrounding quotes Android puts around SSIDs and reject hidden networks. */
    fun cleanSsid(raw: String): String {
        val trimmed = raw.trim().trim('"')
        return if (trimmed.isBlank() || trimmed == "<unknown ssid>") "" else trimmed
    }

    fun signalLabel(dbm: Int?): String = when {
        dbm == null -> "unbekannt"
        dbm >= -50 -> "excellent"
        dbm >= -60 -> "good"
        dbm >= -70 -> "fair"
        dbm >= -85 -> "weak"
        else -> "very weak"
    }

    fun bandLabel(frequencyMhz: Int?): String = when {
        frequencyMhz == null -> ""
        frequencyMhz < 3000 -> "2.4 GHz"
        frequencyMhz < 6000 -> "5 GHz"
        else -> "6 GHz"
    }

    /** Best match for a free-text query against name/SSID/address (case-insensitive). */
    fun <T> bestMatch(query: String, candidates: List<T>, fields: (T) -> List<String>): T? {
        val q = query.trim().lowercase()
        if (q.isBlank() || candidates.isEmpty()) return null
        return candidates.firstOrNull { fields(it).any { f -> f.equals(q, ignoreCase = true) } }
            ?: candidates.firstOrNull { fields(it).any { f -> f.lowercase().contains(q) } }
    }

    fun sortedWifi(networks: List<WifiNetworkInfo>): List<WifiNetworkInfo> =
        networks.filter { it.ssid.isNotBlank() }
            .sortedWith(
                compareByDescending<WifiNetworkInfo> { it.connected }
                    .thenByDescending { it.levelDbm ?: -100 }
                    .thenBy { it.ssid.lowercase() }
            )
            .distinctBy { it.ssid.lowercase() }

    fun sortedNearby(devices: List<NearbyDeviceInfo>): List<NearbyDeviceInfo> =
        devices.distinctBy { it.address.uppercase() }
            .sortedByDescending { it.rssi }

    fun distanceHint(rssi: Int): String = when {
        rssi >= -45 -> "sehr nah"
        rssi >= -60 -> "nah"
        rssi >= -75 -> "mittel"
        else -> "weit"
    }
}
