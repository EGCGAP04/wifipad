package io.github.egcgap04.wifipad.protocol

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class DiscoveryTest {
    // Test vectors from docs/protocol.md.
    private val nonce = 0x01020304u
    private val queryBytes = hex("47 44 01 01 04 03 02 01 00 00").copyOf(42)
    private val reply = DiscoveryReply(nonce, ServerStatus.BUSY, "pc-ñandú")
    private val replyBytes =
        hex("47 44 01 02 04 03 02 01 02 0A 70 63 2D C3 B1 61 6E 64 C3 BA").copyOf(42)

    @Test
    fun `encodes the test vectors`() {
        assertContentEquals(queryBytes, Discovery.encodeQuery(nonce))
        assertContentEquals(replyBytes, Discovery.encodeReply(reply))
    }

    @Test
    fun `decodes the test vectors`() {
        assertEquals(nonce, Discovery.decodeQuery(queryBytes))
        assertEquals(reply, Discovery.decodeReply(replyBytes))
    }

    @Test
    fun `round-trips every status and extreme nonces`() {
        for (nonce in listOf(0u, 1u, Int.MAX_VALUE.toUInt(), UInt.MAX_VALUE)) {
            assertEquals(nonce, Discovery.decodeQuery(Discovery.encodeQuery(nonce)))
            for (status in ServerStatus.entries) {
                val reply = DiscoveryReply(nonce, status, "pc")
                assertEquals(reply, Discovery.decodeReply(Discovery.encodeReply(reply)))
            }
        }
    }

    @Test
    fun `status codes match the spec`() {
        val codes = ServerStatus.entries.associateWith {
            Discovery.encodeReply(DiscoveryReply(nonce, it, ""))[8].toInt()
        }
        assertEquals(
            mapOf(ServerStatus.FREE to 0, ServerStatus.YOURS to 1, ServerStatus.BUSY to 2),
            codes,
        )
    }

    @Test
    fun `a reply is as large as its query`() {
        val longName = DiscoveryReply(nonce, ServerStatus.FREE, "x".repeat(500))
        assertEquals(Discovery.encodeQuery(nonce).size, Discovery.encodeReply(longName).size)
    }

    @Test
    fun `decodes only the given length of a larger buffer`() {
        // What follows the message is not zeros, as in a reused receive buffer.
        val query = queryBytes + ByteArray(22) { 0x7F }
        val reply = replyBytes + ByteArray(22) { 0x7F }
        assertEquals(nonce, Discovery.decodeQuery(query, length = 42))
        assertEquals(this.reply, Discovery.decodeReply(reply, length = 42))
        assertNull(Discovery.decodeQuery(query))
        assertNull(Discovery.decodeReply(reply))
    }

    @Test
    fun `rejects messages with the wrong size`() {
        for (size in listOf(0, 10, 41, 43)) {
            assertNull(Discovery.decodeQuery(queryBytes.copyOf(size)), "query of $size bytes")
            assertNull(Discovery.decodeReply(replyBytes.copyOf(size)), "reply of $size bytes")
        }
        assertNull(Discovery.decodeQuery(queryBytes.copyOf(41), length = 42))
        assertNull(Discovery.decodeReply(replyBytes.copyOf(41), length = 42))
    }

    @Test
    fun `rejects the wrong magic and unknown versions`() {
        val changes = listOf(0 to 'X'.code, 1 to 'X'.code, 1 to 'P'.code, 2 to 0, 2 to 2, 2 to 0xFF)
        for ((index, value) in changes) {
            assertNull(Discovery.decodeQuery(queryBytes.withByte(index, value)), "$index=$value")
            assertNull(Discovery.decodeReply(replyBytes.withByte(index, value)), "$index=$value")
        }
    }

    @Test
    fun `a query is not a reply and a reply is not a query`() {
        assertNull(Discovery.decodeReply(queryBytes))
        assertNull(Discovery.decodeQuery(replyBytes))
        for (type in listOf(0, 3, 0xFF)) {
            assertNull(Discovery.decodeQuery(queryBytes.withByte(3, type)), "type $type")
            assertNull(Discovery.decodeReply(replyBytes.withByte(3, type)), "type $type")
        }
    }

    @Test
    fun `gamepad packets and discovery messages are not confused`() {
        val packet = Protocol.encode(GamepadState.NEUTRAL, seq = 1u)
        assertNull(Discovery.decodeQuery(packet))
        assertNull(Discovery.decodeReply(packet))
        assertNull(Protocol.decode(queryBytes))
        assertNull(Protocol.decode(replyBytes))
        // Not even with the size of the other one.
        assertNull(Discovery.decodeQuery(packet.copyOf(42)))
        assertNull(Protocol.decode(queryBytes.copyOf(20)))
    }

    @Test
    fun `ignores the fields that a query does not use`() {
        val bytes = queryBytes.copyOf().also { it.fill(0xFF.toByte(), fromIndex = 8) }
        assertEquals(nonce, Discovery.decodeQuery(bytes))
    }

    @Test
    fun `rejects replies with an unknown status or an invalid name length`() {
        for (status in listOf(3, 0x80, 0xFF)) {
            assertNull(Discovery.decodeReply(replyBytes.withByte(8, status)), "status $status")
        }
        for (length in listOf(33, 0x80, 0xFF)) {
            assertNull(Discovery.decodeReply(replyBytes.withByte(9, length)), "length $length")
        }
    }

    @Test
    fun `ignores the bytes after the name`() {
        val bytes = replyBytes.copyOf().also { it.fill('x'.code.toByte(), fromIndex = 20) }
        assertEquals(reply, Discovery.decodeReply(bytes))
    }

    @Test
    fun `cuts long names without splitting a character`() {
        assertEquals("x".repeat(32), roundTripName("x".repeat(32)))
        assertEquals("x".repeat(32), roundTripName("x".repeat(33)))
        // "ñ" takes 2 bytes, "€" 3 and the emoji 4: none fits whole after 31 bytes.
        for (last in listOf("ñ", "€", "🎮")) {
            assertEquals("x".repeat(31), roundTripName("x".repeat(31) + last))
        }
        assertEquals("x".repeat(28) + "🎮", roundTripName("x".repeat(28) + "🎮🎮"))
        assertEquals("ñ".repeat(16), roundTripName("ñ".repeat(40)))
    }

    @Test
    fun `accepts an empty name`() {
        assertEquals("", roundTripName(""))
    }

    @Test
    fun `removes characters that could break or disguise a name`() {
        assertEquals("pc", roundTripName("p\u0000\nc\u007F"))
        assertEquals("pc", roundTripName("‮p​c⁦"))
        assertEquals("pc", roundTripName("p  c"))
        // A format character outside the BMP (a tag), which takes two Kotlin chars.
        assertEquals("pc", roundTripName("p󠁁c"))
        assertEquals("", roundTripName("\u0007‮"))
        assertEquals("mi pc 🎮", roundTripName("  mi pc 🎮\t"))
    }

    @Test
    fun `decodes a name that is not valid UTF-8`() {
        // 0xC3 starts a 2-byte character, but the name ends there.
        val bytes = Discovery.encodeReply(reply.copy(name = "pcx")).withByte(12, 0xC3)
        assertEquals("pc�", assertNotNull(Discovery.decodeReply(bytes)).name)
    }

    private fun roundTripName(name: String): String =
        assertNotNull(Discovery.decodeReply(Discovery.encodeReply(reply.copy(name = name)))).name

    private fun hex(text: String): ByteArray =
        text.split(' ').map { it.toInt(16).toByte() }.toByteArray()

    private fun ByteArray.withByte(index: Int, value: Int): ByteArray =
        copyOf().also { it[index] = value.toByte() }
}
