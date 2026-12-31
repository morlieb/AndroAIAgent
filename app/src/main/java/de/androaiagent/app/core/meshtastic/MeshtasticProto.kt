package de.androaiagent.app.core.meshtastic

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

/**
 * Minimal, dependency-free Meshtastic PhoneAPI (protobuf wire format) codec.
 * Sources: meshtastic/protobufs (mesh.proto) + meshtastic-sdk protocol.md.
 * Only the fields the agent needs are decoded; unknown fields are skipped.
 *
 * BLE transport (no stream framing): one FromRadio per read of `fromradio`,
 * one ToRadio per write of `toradio`. Handshake: write want_config_id,
 * drain FromRadio until config_complete_id echoes the nonce.
 */

object MeshtasticUuids {
    const val SERVICE = "6ba1b218-15a8-461f-9fa8-5dcae273eafd"
    const val FROM_RADIO = "2c55e69e-4993-11ed-b878-0242ac120002"
    const val TO_RADIO = "f75c76d2-129e-4dad-a1dd-7866124401e7"
    const val FROM_NUM = "ed9da18c-a800-4f66-a670-aa7547e34453"
    const val DEVICE_INFO_SERVICE = "0000180a-0000-1000-8000-00805f9b34fb"
    const val MANUFACTURER_NAME = "00002a29-0000-1000-8000-00805f9b34fb"
    const val HARDWARE_REVISION = "00002a27-0000-1000-8000-00805f9b34fb"
    const val SOFTWARE_REVISION = "00002a28-0000-1000-8000-00805f9b34fb"
    const val SERIAL_NUMBER = "00002a25-0000-1000-8000-00805f9b34fb"
    const val BROADCAST: Long = 0xFFFFFFFFL
    const val TEXT_MESSAGE_APP = 1
}

data class MeshtasticUser(val id: String = "", val longName: String = "", val shortName: String = "", val hwModel: Int = 0)
data class MeshtasticPosition(val latitudeDeg: Double? = null, val longitudeDeg: Double? = null, val altitudeM: Int? = null)
data class MeshtasticNode(
    val num: Long,
    val user: MeshtasticUser = MeshtasticUser(),
    val position: MeshtasticPosition? = null,
    val snrDb: Double? = null,
    val lastHeardEpochSec: Long? = null,
    val hopsAway: Int? = null,
    val batteryLevel: Int? = null
)
data class MeshtasticMyInfo(
    val myNodeNum: Long = 0L,
    val firmwareVersion: String = "",
    val hwModel: Int = 0
)
data class MeshtasticPacket(
    val id: Long = 0L,
    val from: Long = 0L,
    val to: Long = 0L,
    val channel: Int = 0,
    val rxRssi: Int? = null,
    val rxSnr: Double? = null,
    val hopLimit: Int? = null,
    val hopStart: Int? = null,
    val portNum: Int? = null,
    val textPayload: String? = null,
    val rawPayloadBytes: Int = 0
)

sealed interface MeshtasticEvent {
    data class MyInfo(val info: MeshtasticMyInfo) : MeshtasticEvent
    data class NodeInfo(val node: MeshtasticNode) : MeshtasticEvent
    data class Packet(val packet: MeshtasticPacket) : MeshtasticEvent
    data class ConfigComplete(val id: Long) : MeshtasticEvent
    data class Other(val fieldNumber: Int) : MeshtasticEvent
}

object MeshtasticProto {

    fun isMeshtasticName(name: String): Boolean =
        Regex("^.*_[0-9a-fA-F]{4}$").matches(name.trim())

    // --- Wire encoding -----------------------------------------------------

    private fun varint(value: Long): ByteArray {
        val out = mutableListOf<Byte>()
        var v = value
        while (true) {
            if (v and -128L == 0L) { out.add(v.toByte()); break }
            out.add(((v and 0x7FL) or 0x80L).toByte())
            v = v ushr 7
        }
        return out.toByteArray()
    }

    private fun tag(field: Int, wire: Int): ByteArray = varint(((field shl 3) or wire).toLong())
    private fun fieldVarint(field: Int, value: Long): ByteArray = tag(field, 0) + varint(value)
    private fun fieldFixed32(field: Int, value: Long): ByteArray =
        tag(field, 5) + ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(value.toInt()).array()
    private fun fieldBytes(field: Int, payload: ByteArray): ByteArray =
        tag(field, 2) + varint(payload.size.toLong()) + payload

    fun encodeWantConfig(configId: Int): ByteArray = fieldVarint(3, configId.toLong())

    fun encodeTextPacket(text: String, destination: Long = MeshtasticUuids.BROADCAST, channel: Int = 0): ByteArray {
        val data = fieldVarint(1, MeshtasticUuids.TEXT_MESSAGE_APP.toLong()) +
            fieldBytes(2, text.toByteArray(Charsets.UTF_8))
        val packet = fieldFixed32(2, destination) +
            fieldVarint(3, channel.toLong()) +
            fieldBytes(4, data)
        return fieldBytes(1, packet)
    }

    // --- Wire decoding -----------------------------------------------------

    private class Reader(private val bytes: ByteArray) {
        private var pos = 0
        val done: Boolean get() = pos >= bytes.size

        fun readTag(): Pair<Int, Int> {
            var shift = 0; var key = 0L
            while (pos < bytes.size) {
                val b = bytes[pos++].toLong() and 0xFF
                key = key or ((b and 0x7F) shl shift)
                if (b and 0x80L == 0L) break
                shift += 7
            }
            return (key ushr 3).toInt() to (key and 7).toInt()
        }

        fun readVarint(): Long {
            var shift = 0; var result = 0L
            while (pos < bytes.size) {
                val b = bytes[pos++].toLong() and 0xFF
                result = result or ((b and 0x7F) shl shift)
                if (b and 0x80L == 0L) break
                shift += 7
            }
            return result
        }

        fun readFixed32(): Long {
            require(pos + 4 <= bytes.size) { "truncated fixed32" }
            val v = ByteBuffer.wrap(bytes, pos, 4).order(ByteOrder.LITTLE_ENDIAN).int
            pos += 4
            return v.toLong() and 0xFFFFFFFFL
        }

        fun readFloat(): Double {
            val bits = readFixed32().toInt()
            return java.lang.Float.intBitsToFloat(bits).toDouble()
        }

        fun readBytes(): ByteArray {
            val len = readVarint().toInt()
            require(len >= 0 && pos + len <= bytes.size) { "invalid length $len" }
            return bytes.copyOfRange(pos, pos + len).also { pos += len }
        }

        fun skip(wire: Int) {
            when (wire) {
                0 -> readVarint()
                1 -> { pos += 8 }
                2 -> readBytes()
                5 -> readFixed32()
                else -> throw IllegalArgumentException("unsupported wire type $wire")
            }
        }
    }

    private fun signed32(raw: Long): Int =
        if (raw > Int.MAX_VALUE) (raw - 0x1_0000_0000L).toInt() else raw.toInt()

    fun decodeFromRadio(bytes: ByteArray): MeshtasticEvent? {
        if (bytes.isEmpty()) return null
        val reader = Reader(bytes)
        while (!reader.done) {
            val (field, wire) = reader.readTag()
            when (field) {
                3 -> if (wire == 2) return MeshtasticEvent.MyInfo(decodeMyInfo(reader.readBytes()))
                4 -> if (wire == 2) return MeshtasticEvent.NodeInfo(decodeNodeInfo(reader.readBytes()))
                2 -> if (wire == 2) return MeshtasticEvent.Packet(decodeMeshPacket(reader.readBytes()))
                7 -> if (wire == 0) return MeshtasticEvent.ConfigComplete(reader.readVarint())
                else -> reader.skip(wire)
            }
        }
        return null
    }

    fun decodeMyInfo(bytes: ByteArray): MeshtasticMyInfo {
        var num = 0L; var firmware = ""; var hw = 0
        val r = Reader(bytes)
        while (!r.done) {
            val (f, w) = r.readTag()
            when (f) {
                1 -> if (w == 0) num = r.readVarint()
                5 -> if (w == 2) firmware = r.readBytes().toString(Charsets.UTF_8)
                4 -> if (w == 0) hw = r.readVarint().toInt()
                else -> r.skip(w)
            }
        }
        return MeshtasticMyInfo(num, firmware, hw)
    }

    fun decodeNodeInfo(bytes: ByteArray): MeshtasticNode {
        var num = 0L; var user = MeshtasticUser(); var pos: MeshtasticPosition? = null
        var snr: Double? = null; var lastHeard: Long? = null; var hops: Int? = null; var battery: Int? = null
        val r = Reader(bytes)
        while (!r.done) {
            val (f, w) = r.readTag()
            when (f) {
                1 -> if (w == 0) num = r.readVarint()
                2 -> if (w == 2) user = decodeUser(r.readBytes())
                3 -> if (w == 2) pos = decodePosition(r.readBytes())
                4 -> if (w == 5) snr = r.readFloat()
                5 -> if (w == 5) lastHeard = r.readFixed32()
                6 -> if (w == 2) battery = decodeDeviceMetricsBattery(r.readBytes())
                9 -> if (w == 0) hops = r.readVarint().toInt()
                else -> r.skip(w)
            }
        }
        return MeshtasticNode(num, user, pos, snr, lastHeard, hops, battery)
    }

    private fun decodeDeviceMetricsBattery(bytes: ByteArray): Int? {
        val r = Reader(bytes)
        while (!r.done) {
            val (f, w) = r.readTag()
            if (f == 1 && w == 0) return r.readVarint().toInt()
            r.skip(w)
        }
        return null
    }

    fun decodeUser(bytes: ByteArray): MeshtasticUser {
        var id = ""; var longName = ""; var shortName = ""; var hw = 0
        val r = Reader(bytes)
        while (!r.done) {
            val (f, w) = r.readTag()
            when (f) {
                1 -> if (w == 2) id = r.readBytes().toString(Charsets.UTF_8)
                2 -> if (w == 2) longName = r.readBytes().toString(Charsets.UTF_8)
                3 -> if (w == 2) shortName = r.readBytes().toString(Charsets.UTF_8)
                5 -> if (w == 0) hw = r.readVarint().toInt()
                else -> r.skip(w)
            }
        }
        return MeshtasticUser(id, longName, shortName, hw)
    }

    fun decodePosition(bytes: ByteArray): MeshtasticPosition {
        var lat: Double? = null; var lon: Double? = null; var alt: Int? = null
        val r = Reader(bytes)
        while (!r.done) {
            val (f, w) = r.readTag()
            when (f) {
                1 -> if (w == 5) lat = signed32(r.readFixed32()) / 1e7
                2 -> if (w == 5) lon = signed32(r.readFixed32()) / 1e7
                3 -> if (w == 0) alt = signed32(r.readVarint())
                else -> r.skip(w)
            }
        }
        return MeshtasticPosition(lat, lon, alt)
    }

    fun decodeMeshPacket(bytes: ByteArray): MeshtasticPacket {
        var id = 0L; var from = 0L; var to = 0L; var channel = 0
        var rxRssi: Int? = null; var rxSnr: Double? = null; var hopLimit: Int? = null; var hopStart: Int? = null
        var port: Int? = null; var text: String? = null; var rawLen = 0
        val r = Reader(bytes)
        while (!r.done) {
            val (f, w) = r.readTag()
            when (f) {
                1 -> if (w == 5) from = r.readFixed32()
                2 -> if (w == 5) to = r.readFixed32()
                3 -> if (w == 0) channel = r.readVarint().toInt()
                4 -> if (w == 2) {
                    val (p, t, len) = decodeData(r.readBytes())
                    port = p; text = t; rawLen = len
                }
                5 -> if (w == 2) r.skip(w)
                6 -> if (w == 5) id = r.readFixed32()
                8 -> if (w == 5) rxSnr = r.readFloat()
                9 -> if (w == 0) hopLimit = r.readVarint().toInt()
                12 -> if (w == 0) rxRssi = signed32(r.readVarint())
                14 -> if (w == 0) hopStart = r.readVarint().toInt()
                else -> r.skip(w)
            }
        }
        return MeshtasticPacket(id, from, to, channel, rxRssi, rxSnr, hopLimit, hopStart, port, text, rawLen)
    }

    private fun decodeData(bytes: ByteArray): Triple<Int?, String?, Int> {
        var port: Int? = null; var text: String? = null; var rawLen = 0
        val r = Reader(bytes)
        while (!r.done) {
            val (f, w) = r.readTag()
            when (f) {
                1 -> if (w == 0) port = r.readVarint().toInt()
                2 -> if (w == 2) {
                    val payload = r.readBytes()
                    rawLen = payload.size
                    if (port == MeshtasticUuids.TEXT_MESSAGE_APP) text = payload.toString(Charsets.UTF_8)
                }
                else -> r.skip(w)
            }
        }
        return Triple(port, text, rawLen)
    }

    // --- Formatting ---------------------------------------------------------

    fun formatNode(node: MeshtasticNode): String {
        val name = node.user.longName.ifBlank { node.user.shortName.ifBlank { "!${node.num.toString(16)}" } }
        val parts = mutableListOf(name, "num=${node.num}")
        node.hopsAway?.let { parts += "hops=$it" }
        node.snrDb?.let { parts += "SNR ${it.roundToInt()} dB" }
        node.lastHeardEpochSec?.let { parts += "last_heard=$it" }
        node.position?.let { p ->
            if (p.latitudeDeg != null && p.longitudeDeg != null) {
                parts += "pos=${p.latitudeDeg.format4()},${p.longitudeDeg.format4()}" + (p.altitudeM?.let { "@${it}m" } ?: "")
            }
        }
        node.batteryLevel?.let { parts += "battery=${it}%" }
        return parts.joinToString(" · ")
    }

    fun formatPacket(packet: MeshtasticPacket): String {
        val dest = if (packet.to == MeshtasticUuids.BROADCAST) "broadcast" else packet.to.toString()
        val base = "from=${packet.from} → $dest · ch=${packet.channel}" +
            (packet.rxRssi?.let { " · RSSI $it dBm" } ?: "") +
            (packet.rxSnr?.let { " · SNR ${it.roundToInt()} dB" } ?: "") +
            (packet.hopLimit?.let { " · hop $it" } ?: "")
        return if (packet.textPayload != null) "$base · TEXT: ${packet.textPayload}"
        else "$base · port=${packet.portNum ?: "?"} (${packet.rawPayloadBytes}B)"
    }

    private fun Double.format4(): String = "%.4f".format(this)
}
