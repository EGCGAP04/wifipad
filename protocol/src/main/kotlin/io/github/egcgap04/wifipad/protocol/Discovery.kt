package io.github.egcgap04.wifipad.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Whether a server can be used by the client that asked; [code] is the `status` field. */
enum class ServerStatus(internal val code: Int) {
    /** No client is engaged. */
    FREE(0),

    /** The engaged client is the one that asked (same address and port). */
    YOURS(1),

    /** Another client is engaged. */
    BUSY(2),
}

/**
 * A server's answer to a discovery query. [nonce] is the one of the query. A decoded [name] is safe
 * to show, but it may be empty.
 */
data class DiscoveryReply(val nonce: UInt, val status: ServerStatus, val name: String)

/**
 * Encoding and decoding of the discovery messages (`docs/protocol.md`). They share the UDP port with
 * the gamepad packets of [Protocol], but neither decoder accepts the other's messages.
 *
 * As in [Protocol], only absolute `ByteBuffer` accessors are used.
 */
object Discovery {
    /** Size of both messages: a reply is never larger than its query. */
    const val MESSAGE_SIZE = 42
    const val MAX_NAME_BYTES = 32

    private const val MAGIC_0 = 'G'.code.toByte()
    private const val MAGIC_1 = 'D'.code.toByte()

    private const val TYPE_QUERY = 1
    private const val TYPE_REPLY = 2

    private const val OFFSET_MAGIC = 0
    private const val OFFSET_VERSION = 2
    private const val OFFSET_TYPE = 3
    private const val OFFSET_NONCE = 4
    private const val OFFSET_STATUS = 8
    private const val OFFSET_NAME_LENGTH = 9
    private const val OFFSET_NAME = 10

    fun encodeQuery(nonce: UInt): ByteArray = encode(TYPE_QUERY, nonce)

    /** Returns the nonce of the query, or `null` if the message is not a valid query. */
    fun decodeQuery(bytes: ByteArray, length: Int = bytes.size): UInt? =
        if (isValid(bytes, length, TYPE_QUERY)) nonceOf(bytes) else null

    /** A name longer than [MAX_NAME_BYTES] in UTF-8 is cut at a character boundary. */
    fun encodeReply(reply: DiscoveryReply): ByteArray {
        val name = reply.name.toByteArray(Charsets.UTF_8)
        val nameLength = truncatedLength(name)
        val bytes = encode(TYPE_REPLY, reply.nonce)
        bytes[OFFSET_STATUS] = reply.status.code.toByte()
        bytes[OFFSET_NAME_LENGTH] = nameLength.toByte()
        name.copyInto(bytes, OFFSET_NAME, startIndex = 0, endIndex = nameLength)
        return bytes
    }

    /**
     * Returns `null` if the message is not a valid reply. The caller still has to compare the nonce
     * with the one it sent.
     */
    fun decodeReply(bytes: ByteArray, length: Int = bytes.size): DiscoveryReply? {
        if (!isValid(bytes, length, TYPE_REPLY)) return null
        val statusCode = bytes[OFFSET_STATUS].toInt()
        val status = ServerStatus.entries.find { it.code == statusCode } ?: return null
        val nameLength = bytes[OFFSET_NAME_LENGTH].toInt()
        if (nameLength !in 0..MAX_NAME_BYTES) return null

        val name = String(bytes, OFFSET_NAME, nameLength, Charsets.UTF_8)
        return DiscoveryReply(nonceOf(bytes), status, cleanName(name))
    }

    private fun encode(type: Int, nonce: UInt): ByteArray {
        val bytes = ByteArray(MESSAGE_SIZE)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            .put(OFFSET_MAGIC, MAGIC_0)
            .put(OFFSET_MAGIC + 1, MAGIC_1)
            .put(OFFSET_VERSION, Protocol.VERSION.toByte())
            .put(OFFSET_TYPE, type.toByte())
            .putInt(OFFSET_NONCE, nonce.toInt())
        return bytes
    }

    private fun isValid(bytes: ByteArray, length: Int, type: Int): Boolean =
        length == MESSAGE_SIZE && bytes.size >= MESSAGE_SIZE &&
            bytes[OFFSET_MAGIC] == MAGIC_0 && bytes[OFFSET_MAGIC + 1] == MAGIC_1 &&
            bytes[OFFSET_VERSION].toInt() == Protocol.VERSION &&
            bytes[OFFSET_TYPE].toInt() == type

    private fun nonceOf(bytes: ByteArray): UInt =
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).getInt(OFFSET_NONCE).toUInt()

    /** How many bytes of [utf8] fit in the name field without splitting a character. */
    private fun truncatedLength(utf8: ByteArray): Int {
        if (utf8.size <= MAX_NAME_BYTES) return utf8.size
        var end = MAX_NAME_BYTES
        // 10xxxxxx bytes continue a character: go back to the one that starts it.
        while (end > 0 && utf8[end].toInt() and 0xC0 == 0x80) end--
        return end
    }

    /**
     * Anyone on the network can send a name, so characters that could break or disguise the text on
     * screen (control, text direction, line breaks) are removed.
     */
    private fun cleanName(name: String): String {
        val clean = StringBuilder(name.length)
        var i = 0
        while (i < name.length) {
            val codePoint = name.codePointAt(i)
            when (Character.getType(codePoint).toByte()) {
                Character.CONTROL,
                Character.FORMAT,
                Character.LINE_SEPARATOR,
                Character.PARAGRAPH_SEPARATOR,
                -> Unit
                else -> clean.appendCodePoint(codePoint)
            }
            i += Character.charCount(codePoint)
        }
        return clean.trim().toString()
    }
}
