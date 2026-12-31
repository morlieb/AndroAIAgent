package de.androaiagent.app.android

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import de.androaiagent.app.core.meshtastic.MeshtasticEvent
import de.androaiagent.app.core.meshtastic.MeshtasticMyInfo
import de.androaiagent.app.core.meshtastic.MeshtasticNode
import de.androaiagent.app.core.meshtastic.MeshtasticPacket
import de.androaiagent.app.core.meshtastic.MeshtasticProto
import de.androaiagent.app.core.meshtastic.MeshtasticUuids
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

data class MeshtasticReadResult(
    val ok: Boolean,
    val message: String,
    val manufacturer: String = "",
    val hardwareRevision: String = "",
    val softwareRevision: String = "",
    val serialNumber: String = "",
    val myInfo: MeshtasticMyInfo? = null,
    val nodes: List<MeshtasticNode> = emptyList(),
    val packets: List<MeshtasticPacket> = emptyList(),
    val configComplete: Boolean = false
)

/**
 * Meshtastic BLE (GATT) reader: connects to a node, reads the standard
 * DeviceInformationService, then runs the PhoneAPI handshake
 * (want_config_id → drain fromradio until config_complete_id) and collects
 * my_info, node_info and packets. Synchronous facade over GATT callbacks
 * (tools run on IO threads); every wait is bounded by a timeout.
 */
class MeshtasticBleAdapter(private val context: Context) {

    private val handler = Handler(Looper.getMainLooper())

    private fun bluetoothAdapter(): BluetoothAdapter? =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    fun hasPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        return context.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
    }

    fun readDevice(address: String, timeoutSeconds: Int = 20): MeshtasticReadResult {
        val adapter = bluetoothAdapter() ?: return MeshtasticReadResult(false, "Kein Bluetooth-Adapter.")
        if (!adapter.isEnabled) return MeshtasticReadResult(false, "Bluetooth ist AUS.")
        if (!hasPermission()) return MeshtasticReadResult(false, "Berechtigung BLUETOOTH_CONNECT fehlt.")
        val device = runCatching { adapter.getRemoteDevice(address.uppercase()) }.getOrNull()
            ?: return MeshtasticReadResult(false, "Gerät '$address' nicht gefunden.")
        val session = Session(device, timeoutSeconds.coerceIn(10, 40))
        session.start()
        val result = session.awaitResult()
        return result ?: MeshtasticReadResult(false, "Meshtastic-Zugriff zeitüberschritten (${timeoutSeconds}s) — Gerät antwortet nicht oder ist kein Meshtastic-Knoten.")
    }

    fun sendText(address: String, text: String): MeshtasticReadResult {
        val result = readDevice(address, timeoutSeconds = 20)
        if (!result.ok) return result
        // Handshake already proved connectivity; a fresh short connection writes the packet.
        return sendTextOnly(context, address, text)
    }

    private enum class Stage { CONNECTING, DISCOVERING, READING_DEVICE_INFO, HANDSHAKE, DONE }

    private inner class Session(
        private val device: BluetoothDevice,
        private val timeoutSeconds: Int
    ) {
        private val latch = CountDownLatch(1)
        @Volatile private var result: MeshtasticReadResult? = null
        private var gatt: BluetoothGatt? = null
        private val nodes = mutableListOf<MeshtasticNode>()
        private val packets = mutableListOf<MeshtasticPacket>()
        private var myInfo: MeshtasticMyInfo? = null
        private var manufacturer = ""
        private var hardwareRevision = ""
        private var softwareRevision = ""
        private var serialNumber = ""
        private var configComplete = false
        private var configId = 0
        private var fromRadioChar: BluetoothGattCharacteristic? = null
        private var toRadioChar: BluetoothGattCharacteristic? = null
        private var stage = Stage.CONNECTING

        fun start() {
            configId = (1..1_000_000).random()
            gatt = device.connectGatt(context.applicationContext, false, callback)
            Thread {
                Thread.sleep(timeoutSeconds * 1000L)
                if (latch.count > 0) finish(MeshtasticReadResult(false, "Meshtastic-Zugriff zeitüberschritten (${timeoutSeconds}s)."))
            }.start()
        }

        fun awaitResult(): MeshtasticReadResult? {
            latch.await((timeoutSeconds + 5).toLong(), TimeUnit.SECONDS)
            return result
        }

        private fun finish(r: MeshtasticReadResult) {
            if (latch.count > 0) {
                result = r
                runCatching { gatt?.disconnect() }
                runCatching { gatt?.close() }
                latch.countDown()
            }
        }

        private val callback = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    stage = Stage.DISCOVERING
                    runCatching { gatt.requestMtu(517) }
                    gatt.discoverServices()
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    if (stage != Stage.DONE && result == null) {
                        finish(MeshtasticReadResult(false, "Verbindung zu ${device.name ?: device.address} getrennt (Status $status)."))
                    }
                }
            }

            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                if (status != BluetoothStatusCodes.SUCCESS) {
                    finish(MeshtasticReadResult(false, "Service-Discovery fehlgeschlagen (Status $status)."))
                    return
                }
                val mesh = gatt.getService(UUID.fromString(MeshtasticUuids.SERVICE))
                if (mesh == null) {
                    finish(MeshtasticReadResult(false, "${device.name ?: device.address} hat keinen Meshtastic-Service (6BA1B218) — kein Meshtastic-Knoten?"))
                    return
                }
                fromRadioChar = mesh.getCharacteristic(UUID.fromString(MeshtasticUuids.FROM_RADIO))
                toRadioChar = mesh.getCharacteristic(UUID.fromString(MeshtasticUuids.TO_RADIO))
                if (fromRadioChar == null || toRadioChar == null) {
                    finish(MeshtasticReadResult(false, "Meshtastic fromradio/toradio Characteristic fehlt."))
                    return
                }
                stage = Stage.READING_DEVICE_INFO
                readDeviceInfo(gatt)
            }

            private fun readDeviceInfo(gatt: BluetoothGatt) {
                val svc = gatt.getService(UUID.fromString(MeshtasticUuids.DEVICE_INFO_SERVICE))
                val chars = listOf(
                    MeshtasticUuids.MANUFACTURER_NAME to { v: String -> manufacturer = v },
                    MeshtasticUuids.HARDWARE_REVISION to { v: String -> hardwareRevision = v },
                    MeshtasticUuids.SOFTWARE_REVISION to { v: String -> softwareRevision = v },
                    MeshtasticUuids.SERIAL_NUMBER to { v: String -> serialNumber = v }
                ).mapNotNull { (uuid, setter) ->
                    svc?.getCharacteristic(UUID.fromString(uuid))?.let { it to setter }
                }
                if (chars.isEmpty()) { startHandshake(gatt); return }
                var pending = chars.size
                for ((char, setter) in chars) {
                    runCatching { gatt.readCharacteristic(char) }
                        .onFailure { if (--pending <= 0) startHandshake(gatt) }
                }
                // Completion is detected in onCharacteristicRead via pending counter stored in a field.
                pendingReads = pending
                pendingSetters = chars.associateBy({ it.first.uuid }, { it.second })
            }

            private var pendingReads = 0
            private var pendingSetters: Map<UUID, (String) -> Unit> = emptyMap()

            override fun onCharacteristicRead(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
                if (stage == Stage.READING_DEVICE_INFO) {
                    pendingSetters[characteristic.uuid]?.invoke(String(value, Charsets.UTF_8))
                    if (--pendingReads <= 0) startHandshake(gatt)
                    return
                }
                if (characteristic.uuid == UUID.fromString(MeshtasticUuids.FROM_RADIO)) {
                    val event = MeshtasticProto.decodeFromRadio(value)
                    when (event) {
                        is MeshtasticEvent.MyInfo -> myInfo = event.info
                        is MeshtasticEvent.NodeInfo -> nodes += event.node
                        is MeshtasticEvent.Packet -> packets += event.packet
                        is MeshtasticEvent.ConfigComplete -> {
                            configComplete = event.id == configId.toLong()
                            finish(MeshtasticReadResult(
                                ok = true,
                                message = "Meshtastic ausgelesen: ${nodes.size} Knoten, ${packets.size} Pakete, config_complete=$configComplete",
                                manufacturer, hardwareRevision, softwareRevision, serialNumber, myInfo, nodes, packets, configComplete
                            ))
                            return
                        }
                        else -> { /* unknown/empty: keep draining */ }
                    }
                    if (value.isNotEmpty()) {
                        // Queue may hold more messages: drain one more read.
                        runCatching { gatt.readCharacteristic(fromRadioChar!!) }
                    }
                }
            }

            override fun onCharacteristicWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
                if (stage == Stage.HANDSHAKE && status == BluetoothStatusCodes.SUCCESS) {
                    // Drain fromradio until config_complete_id or empty reads.
                    runCatching { gatt.readCharacteristic(fromRadioChar!!) }
                }
            }

            override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
                // Discovery already triggered in onConnectionStateChange; nothing to do.
            }
        }

        private fun startHandshake(gatt: BluetoothGatt) {
            stage = Stage.HANDSHAKE
            val char = toRadioChar ?: return
            val payload = MeshtasticProto.encodeWantConfig(configId)
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    gatt.writeCharacteristic(char, payload, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)
                } else {
                    @Suppress("DEPRECATION")
                    char.value = payload
                    @Suppress("DEPRECATION")
                    gatt.writeCharacteristic(char)
                }
            }.onFailure { finish(MeshtasticReadResult(false, "want_config_id konnte nicht geschrieben werden: ${it.message}")) }
        }

    }

    private fun sendTextOnly(context: Context, address: String, text: String): MeshtasticReadResult {
        val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
                ?: return MeshtasticReadResult(false, "Kein Bluetooth-Adapter.")
            val device = runCatching { adapter.getRemoteDevice(address.uppercase()) }.getOrNull()
                ?: return MeshtasticReadResult(false, "Gerät '$address' nicht gefunden.")
            val latch = CountDownLatch(1)
            var done: MeshtasticReadResult? = null
            var gatt: BluetoothGatt? = null
            val cb = object : BluetoothGattCallback() {
                override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
                    if (newState == BluetoothProfile.STATE_CONNECTED) g.discoverServices()
                }
                override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
                    val mesh = g.getService(UUID.fromString(MeshtasticUuids.SERVICE))
                    val char = mesh?.getCharacteristic(UUID.fromString(MeshtasticUuids.TO_RADIO))
                    if (char == null) {
                        done = MeshtasticReadResult(false, "Meshtastic-Service/Characteristic fehlt.")
                        latch.countDown(); return
                    }
                    runCatching {
                        val payload = MeshtasticProto.encodeTextPacket(text)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            g.writeCharacteristic(char, payload, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)
                        } else {
                            @Suppress("DEPRECATION") char.value = payload
                            @Suppress("DEPRECATION") g.writeCharacteristic(char)
                        }
                    }.onFailure {
                        done = MeshtasticReadResult(false, "Text-Paket konnte nicht geschrieben werden: ${it.message}")
                        latch.countDown()
                    }
                }
                override fun onCharacteristicWrite(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
                    done = if (status == BluetoothStatusCodes.SUCCESS) {
                        MeshtasticReadResult(true, "Text-Paket an ${device.name ?: device.address} gesendet (${text.length} Zeichen, Broadcast).")
                    } else {
                        MeshtasticReadResult(false, "Text-Paket abgelehnt (Status $status).")
                    }
                    latch.countDown()
                }
            }
            gatt = device.connectGatt(context.applicationContext, false, cb)
            latch.await(15, TimeUnit.SECONDS)
            runCatching { gatt?.disconnect() }; runCatching { gatt?.close() }
            return done ?: MeshtasticReadResult(false, "Text-Versand zeitüberschritten.")
        }
    }

