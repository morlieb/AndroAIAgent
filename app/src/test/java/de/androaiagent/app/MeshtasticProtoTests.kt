package de.androaiagent.app

import de.androaiagent.app.core.meshtastic.MeshtasticEvent
import de.androaiagent.app.core.meshtastic.MeshtasticProto
import de.androaiagent.app.core.meshtastic.MeshtasticUuids
import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class MeshtasticProtoTests {

    // Tiny wire encoder for building test fixtures (mirrors proto3 wire format).
    private fun varint(v: Long): ByteArray {
        val out = mutableListOf<Byte>(); var x = v
        while (true) {
            if (x and -128L == 0L) { out.add(x.toByte()); break }
            out.add(((x and 0x7F) or 0x80L).toByte()); x = x ushr 7
        }
        return out.toByteArray()
    }
    private fun tag(f: Int, w: Int) = varint(((f shl 3) or w).toLong())
    private fun fv(f: Int, v: Long) = tag(f, 0) + varint(v)
    private fun ff(f: Int, v: Long) = tag(f, 5) + ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v.toInt()).array()
    private fun fb(f: Int, p: ByteArray) = tag(f, 2) + varint(p.size.toLong()) + p
    private fun fs(f: Int, s: String) = fb(f, s.toByteArray(Charsets.UTF_8))
    private fun ff32(f: Int, v: Float) = ff(f, java.lang.Float.floatToIntBits(v).toLong())

    @Test
    fun wantConfigEncode() {
        val bytes = MeshtasticProto.encodeWantConfig(42)
        // field 3, wire 0 -> tag 0x18, value 42
        assertArrayEquals(byteArrayOf(0x18, 42), bytes)
    }

    @Test
    fun decodeMyInfo() {
        val myInfo = fv(1, 1234567L) + fs(5, "2.7.0") + fv(4, 32)
        val event = MeshtasticProto.decodeFromRadio(fb(3, myInfo))
        assertTrue(event is MeshtasticEvent.MyInfo)
        val info = (event as MeshtasticEvent.MyInfo).info
        assertEquals(1234567L, info.myNodeNum)
        assertEquals("2.7.0", info.firmwareVersion)
        assertEquals(32, info.hwModel)
    }

    @Test
    fun decodeNodeInfoWithUserAndPosition() {
        val user = fs(1, "!abcd1234") + fs(2, "Test Node") + fs(3, "TN") + fv(5, 32)
        val position = ff(1, (48.1375 * 1e7).toLong()) + ff(2, (11.5820 * 1e7).toLong()) + fv(3, 520)
        val node = fv(1, 999L) + fb(2, user) + fb(3, position) + ff32(4, 7.5f) + ff(5, 1700000000L) + fv(9, 2)
        val event = MeshtasticProto.decodeFromRadio(fb(4, node))
        val n = (event as MeshtasticEvent.NodeInfo).node
        assertEquals(999L, n.num)
        assertEquals("Test Node", n.user.longName)
        assertEquals(7.5, n.snrDb!!, 1e-9)
        assertEquals(1700000000L, n.lastHeardEpochSec)
        assertEquals(2, n.hopsAway)
        assertEquals(48.1375, n.position!!.latitudeDeg!!, 1e-9)
        assertEquals(520, n.position!!.altitudeM)
    }

    @Test
    fun decodeTextPacket() {
        val data = fv(1, 1) + fb(2, "Hallo Mesh!".toByteArray(Charsets.UTF_8))
        val packet = ff(1, 111L) + ff(2, 0xFFFFFFFFL) + fv(3, 0) + fb(4, data) + ff(6, 777L) + fv(12, -62L)
        val event = MeshtasticProto.decodeFromRadio(fb(2, packet))
        val p = (event as MeshtasticEvent.Packet).packet
        assertEquals(111L, p.from)
        assertEquals(MeshtasticUuids.BROADCAST, p.to)
        assertEquals(777L, p.id)
        assertEquals(-62, p.rxRssi)
        assertEquals(1, p.portNum)
        assertEquals("Hallo Mesh!", p.textPayload)
        assertTrue(MeshtasticProto.formatPacket(p).contains("TEXT: Hallo Mesh!"))
    }

    @Test
    fun configCompleteAndEmpty() {
        assertEquals(MeshtasticEvent.ConfigComplete(42), MeshtasticProto.decodeFromRadio(fv(7, 42)))
        assertNull(MeshtasticProto.decodeFromRadio(ByteArray(0)))
    }

    @Test
    fun textPacketRoundTrip() {
        val encoded = MeshtasticProto.encodeTextPacket("Ping", MeshtasticUuids.BROADCAST, 0)
        // Decode as ToRadio{packet=1}: extract inner MeshPacket bytes.
        val r = encoded.toList()
        assertEquals(0x0A.toByte(), r[0]) // field 1, wire 2
        val len = r[1].toInt()
        val inner = encoded.copyOfRange(2, 2 + len)
        val packet = MeshtasticProto.decodeMeshPacket(inner)
        assertEquals(MeshtasticUuids.BROADCAST, packet.to)
        assertEquals("Ping", packet.textPayload)
    }

    @Test
    fun meshtasticNameDetection() {
        assertTrue(MeshtasticProto.isMeshtasticName("Meshtastic_6367"))
        assertTrue(MeshtasticProto.isMeshtasticName("Meshtastic_ab12"))
        assertFalse(MeshtasticProto.isMeshtasticName("JBL_Speaker"))
        assertFalse(MeshtasticProto.isMeshtasticName("Meshtastic_123"))
    }
}
