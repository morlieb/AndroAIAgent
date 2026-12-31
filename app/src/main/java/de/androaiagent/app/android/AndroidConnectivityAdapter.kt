package de.androaiagent.app.android

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSpecifier
import android.os.Build
import androidx.core.content.ContextCompat
import de.androaiagent.app.core.connectivity.BluetoothDeviceInfo
import de.androaiagent.app.core.connectivity.ConnectivityHelpers
import de.androaiagent.app.core.connectivity.NearbyDeviceInfo
import de.androaiagent.app.core.connectivity.WifiNetworkInfo
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Agent-only connectivity control plane: Bluetooth, Wi-Fi and nearby (BLE) devices.
 * There is intentionally NO manual UI toggle for these — every change goes through
 * the agent tools (category `connectivity`), which are gated by PolicyEngine
 * (CONFIRM_REQUIRED / DEVICE_SYSTEM) and the `deviceControlAllowed` opt-in.
 *
 * Honesty rule: APIs Android forbids from the background (enabling Bluetooth,
 * connecting to a Wi-Fi network from a non-Activity context) return a clear
 * "system confirmation required" result instead of pretending to succeed.
 * Newer-only APIs (removeBond, API 33+) are invoked via reflection so this
 * file compiles against any android.jar stub.
 */
class AndroidConnectivityAdapter(private val context: Context) {

    fun hasBluetoothPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        return ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED
    }

    fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    private fun bluetoothAdapter(): BluetoothAdapter? =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    fun bluetoothStatus(): Pair<Boolean, String> {
        val adapter = bluetoothAdapter() ?: return false to "Kein Bluetooth-Adapter auf diesem Gerät."
        return true to "Bluetooth: ${if (adapter.isEnabled) "AN" else "AUS"}"
    }

    fun listBondedDevices(): Pair<List<BluetoothDeviceInfo>, String> {
        val adapter = bluetoothAdapter() ?: return emptyList<BluetoothDeviceInfo>() to "Kein Bluetooth-Adapter."
        if (!hasBluetoothPermission()) return emptyList<BluetoothDeviceInfo>() to "Berechtigung BLUETOOTH_CONNECT fehlt."
        val connectedAddresses = connectedDeviceAddresses()
        return try {
            adapter.bondedDevices.map { dev ->
                BluetoothDeviceInfo(
                    name = dev.name?.ifBlank { dev.address } ?: dev.address,
                    address = dev.address,
                    bonded = dev.bondState == BluetoothDevice.BOND_BONDED,
                    connected = dev.address.uppercase() in connectedAddresses,
                    type = when (dev.type) {
                        BluetoothDevice.DEVICE_TYPE_CLASSIC -> "classic"
                        BluetoothDevice.DEVICE_TYPE_LE -> "LE"
                        BluetoothDevice.DEVICE_TYPE_DUAL -> "dual"
                        else -> "unknown"
                    }
                )
            }.sortedBy { it.name.lowercase() } to "Gekoppelte Geräte gelistet."
        } catch (e: Exception) {
            emptyList<BluetoothDeviceInfo>() to "Gekoppelte Geräte nicht lesbar: ${e.message}"
        }
    }

    private fun connectedDeviceAddresses(): Set<String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !hasBluetoothPermission()) return emptySet()
        val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager ?: return emptySet()
        return runCatching {
            (manager.getConnectedDevices(BluetoothProfile.A2DP) +
                manager.getConnectedDevices(BluetoothProfile.HEADSET)).map { it.address.uppercase() }.toSet()
        }.getOrDefault(emptySet())
    }

    /** Start pairing (bonding) with a known address — the user confirms on the peer device. */
    fun pairDevice(address: String): Pair<Boolean, String> {
        val adapter = bluetoothAdapter() ?: return false to "Kein Bluetooth-Adapter."
        if (!adapter.isEnabled) return false to "Bluetooth ist AUS — bitte zuerst einschalten (Agent-Tool connectivity_bluetooth_toggle)."
        if (!hasBluetoothPermission()) return false to "Berechtigung BLUETOOTH_CONNECT fehlt."
        val device = runCatching { adapter.getRemoteDevice(address.uppercase()) }.getOrNull()
            ?: return false to "Gerät '$address' nicht gefunden."
        return runCatching {
            val started = device.createBond()
            (started) to if (started) "Kopplung angefragt für ${device.name ?: address} — bitte am Gerät bestätigen."
            else "Kopplung nicht gestartet für $address."
        }.getOrElse { false to "Kopplung fehlgeschlagen: ${it.message}" }
    }

    fun forgetDevice(address: String): Pair<Boolean, String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return false to "Entkoppeln ist ab Android 13 verfügbar — bitte über die System-Einstellungen."
        }
        val adapter = bluetoothAdapter() ?: return false to "Kein Bluetooth-Adapter."
        if (!hasBluetoothPermission()) return false to "Berechtigung BLUETOOTH_CONNECT fehlt."
        val device = runCatching { adapter.getRemoteDevice(address.uppercase()) }.getOrNull()
            ?: return false to "Gerät '$address' nicht gefunden."
        // removeBond() is API 33+ only; call via reflection.
        return runCatching {
            val method = BluetoothDevice::class.java.getMethod("removeBond")
            val done = method.invoke(device) as? Boolean ?: false
            done to if (done) "Vergessen: ${device.name ?: address}" else "Konnte ${device.name ?: address} nicht vergessen."
        }.getOrElse { false to "Vergessen fehlgeschlagen: ${it.message}" }
    }

    /** Enable requires a user-confirmed system request; disable directly where allowed. */
    fun setBluetoothEnabled(enabled: Boolean): Pair<Boolean, String> {
        val adapter = bluetoothAdapter() ?: return false to "Kein Bluetooth-Adapter."
        if (!enabled) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !hasBluetoothPermission()) {
                return false to "Berechtigung BLUETOOTH_CONNECT fehlt."
            }
            return runCatching {
                val ok = adapter.disable()
                ok to if (ok) "Bluetooth wird ausgeschaltet." else "Bluetooth konnte nicht ausgeschaltet werden."
            }.getOrElse { false to "Bluetooth-Ausschalten fehlgeschlagen: ${it.message}" }
        }
        return false to "Bluetooth-Einschalten erfordert die System-Bestätigung: bitte 'Bluetooth einschalten' in den Einstellungen bestätigen."
    }

    fun wifiStatus(): Pair<Boolean, String> {
        val wifi = context.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            ?: return false to "Kein Wi-Fi-Adapter auf diesem Gerät."
        val info = runCatching { wifi.connectionInfo }.getOrNull()
        val ssid = info?.ssid?.let { ConnectivityHelpers.cleanSsid(it) }.orEmpty()
        return true to "Wi-Fi: ${if (wifi.isWifiEnabled) "AN" else "AUS"}${if (ssid.isNotBlank()) " · verbunden mit '$ssid'" else ""}"
    }

    @Suppress("DEPRECATION")
    fun listWifiNetworks(): Pair<List<WifiNetworkInfo>, String> {
        val wifi = context.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            ?: return emptyList<WifiNetworkInfo>() to "Kein Wi-Fi-Adapter."
        if (!wifi.isWifiEnabled) return emptyList<WifiNetworkInfo>() to "Wi-Fi ist AUS."
        if (!hasLocationPermission() && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return emptyList<WifiNetworkInfo>() to "Für Wi-Fi-Scan ist die Standortberechtigung erforderlich."
        }
        val scanOk = runCatching { wifi.startScan() }.getOrDefault(false)
        val results = runCatching { wifi.scanResults }.getOrNull().orEmpty()
        val saved = runCatching {
            wifi.configuredNetworks?.mapNotNull { ConnectivityHelpers.cleanSsid(it.SSID).takeIf { s -> s.isNotBlank() } }?.toSet()
        }.getOrNull().orEmpty()
        val currentRaw = runCatching { wifi.connectionInfo?.ssid }.getOrNull().orEmpty()
        val currentSsid = ConnectivityHelpers.cleanSsid(currentRaw)
        val nets = ConnectivityHelpers.sortedWifi(results.map { r ->
            val clean = ConnectivityHelpers.cleanSsid(r.SSID)
            WifiNetworkInfo(
                ssid = clean,
                bssid = r.BSSID,
                levelDbm = r.level,
                frequencyMhz = r.frequency,
                secured = r.capabilities.contains("WPA") || r.capabilities.contains("WEP") || r.capabilities.contains("EAP"),
                saved = clean.lowercase() in saved.map { it.lowercase() }.toSet(),
                connected = clean.isNotBlank() && clean == currentSsid
            )
        })
        return nets to if (scanOk) "Wi-Fi-Scan gestartet (${nets.size} Netze)." else "Wi-Fi-Scan nicht gestartet (${nets.size} bekannte Netze)."
    }

    /**
     * Request a Wi-Fi connection through ConnectivityManager. This always surfaces a
     * system confirmation (Android 10+); the result reports the request, not a
     * guaranteed connection.
     */
    fun connectWifi(ssid: String, passphrase: String = ""): Pair<Boolean, String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return false to "Sichere Wi-Fi-Verbindung ist ab Android 10 verfügbar — bitte über die System-Einstellungen."
        }
        val clean = ConnectivityHelpers.cleanSsid(ssid)
        if (clean.isBlank()) return false to "SSID ist leer."
        val specifier = runCatching {
            val builder = WifiNetworkSpecifier.Builder().setSsid(clean)
            if (passphrase.isNotBlank()) builder.setWpa2Passphrase(passphrase)
            builder.build()
        }.getOrElse { return false to "Wi-Fi-Anfrage ungültig: ${it.message}" }
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false to "ConnectivityManager nicht verfügbar."
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .setNetworkSpecifier(specifier)
            .build()
        return runCatching {
            cm.requestNetwork(request, object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) { /* System confirmation accepted. */ }
                override fun onUnavailable() { /* System confirmation declined — surfaced by the OS UI. */ }
            })
            true to "Wi-Fi-Verbindungsanfrage für '$clean' gesendet — bitte die System-Bestätigung bestätigen."
        }.getOrElse { false to "Wi-Fi-Verbindung fehlgeschlagen: ${it.message}" }
    }

    fun disconnectWifi(): Pair<Boolean, String> {
        val wifi = context.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            ?: return false to "Kein Wi-Fi-Adapter."
        return runCatching {
            val ok = wifi.disconnect()
            ok to if (ok) "Wi-Fi-Verbindung wird getrennt." else "Wi-Fi konnte nicht getrennt werden."
        }.getOrElse { false to "Wi-Fi-Trennen fehlgeschlagen: ${it.message}" }
    }

    /** Short BLE discovery (default 4 s) via the legacy LeScan callback. Returns what was heard, never connects. */
    @Suppress("DEPRECATION")
    fun scanNearby(scanSeconds: Int = 4): Pair<List<NearbyDeviceInfo>, String> {
        val adapter = bluetoothAdapter() ?: return emptyList<NearbyDeviceInfo>() to "Kein Bluetooth-Adapter."
        if (!adapter.isEnabled) return emptyList<NearbyDeviceInfo>() to "Bluetooth ist AUS — BLE-Scan nicht möglich."
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !hasBluetoothPermission()) {
            return emptyList<NearbyDeviceInfo>() to "Berechtigung BLUETOOTH_SCAN fehlt."
        }
        val found = linkedMapOf<String, NearbyDeviceInfo>()
        val latch = CountDownLatch(1)
        val callback = BluetoothAdapter.LeScanCallback { device, rssi, _ ->
            val name = device.name?.ifBlank { device.address } ?: device.address
            found[device.address.uppercase()] = NearbyDeviceInfo(name, device.address, rssi)
        }
        return runCatching {
            adapter.startLeScan(callback)
            latch.await(scanSeconds.coerceIn(2, 10).toLong(), TimeUnit.SECONDS)
            adapter.stopLeScan(callback)
            ConnectivityHelpers.sortedNearby(found.values.toList()) to "BLE-Scan abgeschlossen (${found.size} Geräte in ${scanSeconds.coerceIn(2, 10)}s)."
        }.getOrElse {
            runCatching { adapter.stopLeScan(callback) }
            emptyList<NearbyDeviceInfo>() to "BLE-Scan fehlgeschlagen: ${it.message}"
        }
    }
}
