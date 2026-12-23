package io.github.egcgap04.wifipad.server

import io.github.egcgap04.wifipad.protocol.GamepadState
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Virtual Xbox 360 pad made by VIIPER (https://github.com/Alia5/VIIPER), a separate program that has to be
 * running on this PC. It works on Windows and Linux.
 *
 * Not thread-safe. Closing it removes the pad; if this process dies, VIIPER removes it after 5 s.
 */
class ViiperGamepad private constructor(
    private val api: ViiperApi,
    private val bus: Int,
    private val device: String,
    private val stream: Socket,
) : AutoCloseable {
    private var state = GamepadState.NEUTRAL

    /** Sends [new], if it changed. Throws [IllegalStateException] if VIIPER is gone. */
    fun update(new: GamepadState) {
        if (new == state) return
        try {
            // The pad answers with the vibration that games ask for. Nobody uses it yet, but it has to be read.
            val input = stream.getInputStream()
            input.skip(input.available().toLong())
            stream.getOutputStream().write(encodeXbox360(new))
        } catch (e: IOException) {
            throw IllegalStateException("VIIPER closed the gamepad. Did it stop? (${e.message})", e)
        }
        state = new
    }

    override fun close() {
        stream.close()
        try {
            api.request("bus/$bus/remove $device")
        } catch (e: IOException) {
            // VIIPER is gone, and the pad with it.
        }
    }

    companion object {
        /** Throws [IllegalStateException] with a message for the user if VIIPER cannot create the pad. */
        fun create(api: ViiperApi = ViiperApi()): ViiperGamepad = try {
            val bus = api.firstBus() ?: api.createBus()
            val device = api.addXbox360(bus)
            ViiperGamepad(api, bus, device, api.open("bus/$bus/$device"))
        } catch (e: IOException) {
            throw IllegalStateException("VIIPER does not work. Is it running? (${e.message})", e)
        }
    }
}

/** The few commands of the VIIPER API that wifipad needs. All of them throw [IOException] if they fail. */
class ViiperApi(
    private val address: InetSocketAddress = InetSocketAddress(InetAddress.getLoopbackAddress(), DEFAULT_PORT),
) {
    fun firstBus(): Int? = Regex(""""buses"\s*:\s*\[\s*(\d+)""").find(request("bus/list"))?.groupValues?.get(1)?.toInt()

    fun createBus(): Int = field(request("bus/create"), "busId").toInt()

    /** Returns the ID of the new device. */
    fun addXbox360(bus: Int): String = field(request("""bus/$bus/add {"type":"xbox360"}"""), "devId")

    /** Sends [command] and returns the whole answer: VIIPER closes the connection after it. */
    fun request(command: String): String = open(command).use { socket ->
        socket.soTimeout = TIMEOUT_MILLIS
        val answer = socket.getInputStream().readAllBytes().toString(Charsets.UTF_8).trim('\u0000', '\n', ' ')
        if (Regex(""""status"\s*:\s*[45]\d\d""").containsMatchIn(answer)) throw IOException("$command: $answer")
        answer
    }

    /** Sends [command] and leaves the connection open. */
    fun open(command: String): Socket {
        val socket = Socket()
        try {
            socket.tcpNoDelay = true // Each state goes out at once.
            socket.connect(address, TIMEOUT_MILLIS)
            socket.getOutputStream().write("$command\u0000".toByteArray())
        } catch (e: IOException) {
            socket.close()
            throw e
        }
        return socket
    }

    /** The answers are flat JSON objects, with short names and numbers: no need for a parser. */
    private fun field(json: String, name: String): String =
        Regex(""""$name"\s*:\s*"?([^",}\s]+)""").find(json)?.groupValues?.get(1)
            ?: throw IOException("unexpected answer: $json")

    companion object {
        const val DEFAULT_PORT = 3242
        private const val TIMEOUT_MILLIS = 5000
    }
}

/** The bits of the Windows XInput API (`XINPUT_GAMEPAD`), which VIIPER also uses. */
private val XINPUT_BUTTONS = listOf(
    GamepadState.DPAD_UP to 0x0001,
    GamepadState.DPAD_DOWN to 0x0002,
    GamepadState.DPAD_LEFT to 0x0004,
    GamepadState.DPAD_RIGHT to 0x0008,
    GamepadState.START to 0x0010,
    GamepadState.BACK to 0x0020,
    GamepadState.L3 to 0x0040,
    GamepadState.R3 to 0x0080,
    GamepadState.LB to 0x0100,
    GamepadState.RB to 0x0200,
    GamepadState.GUIDE to 0x0400,
    GamepadState.A to 0x1000,
    GamepadState.B to 0x2000,
    GamepadState.X to 0x4000,
    GamepadState.Y to 0x8000,
)

/** The `xbox360` packet of VIIPER: 20 bytes, little-endian. The last 6 are reserved. */
internal fun encodeXbox360(state: GamepadState): ByteArray {
    val bytes = ByteArray(20)
    ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        .putInt(xinputButtons(state))
        .put(state.lt.toByte())
        .put(state.rt.toByte())
        .putShort(state.lx.toShort())
        .putShort(flipped(state.ly))
        .putShort(state.rx.toShort())
        .putShort(flipped(state.ry))
    return bytes
}

private fun xinputButtons(state: GamepadState): Int {
    var bits = 0
    for ((button, bit) in XINPUT_BUTTONS) if (state.isPressed(button)) bits = bits or bit
    // Opposite directions cancel out, as docs/protocol.md asks.
    if (bits and 0x0003 == 0x0003) bits = bits and 0x0003.inv()
    if (bits and 0x000C == 0x000C) bits = bits and 0x000C.inv()
    return bits
}

/** Up is negative in the protocol and positive in XInput. The opposite of -32768 does not fit: use 32767. */
private fun flipped(axis: Int): Short = minOf(-axis, GamepadState.AXIS_MAX).toShort()
