package io.github.egcgap04.wifipad.server

import io.github.egcgap04.wifipad.protocol.Discovery
import io.github.egcgap04.wifipad.protocol.DiscoveryReply
import io.github.egcgap04.wifipad.protocol.GamepadState
import io.github.egcgap04.wifipad.protocol.Protocol
import java.io.File
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.SocketAddress
import java.net.SocketException
import java.net.SocketTimeoutException
import kotlin.system.exitProcess

private const val USAGE = """Usage: server [--port PORT]

Receives wifipad packets over UDP and exposes them as a virtual gamepad. It also tells the name of
this PC to the wifipad clients that look for servers on the network.

Options:
  --port PORT   UDP port to listen on (default: 7654)
  --viiper      Create the gamepad with VIIPER, which has to be running (always so on Windows)
  -h, --help    Show this help"""

// How often receive() wakes up to check the client timeout.
private const val POLL_MILLIS = 50

// Larger than any message, so oversized datagrams are not truncated to a valid size.
internal const val RECEIVE_BUFFER_SIZE = 64

private val isWindows = System.getProperty("os.name").startsWith("Windows")

internal data class Options(
    val port: Int = Protocol.DEFAULT_PORT,
    val viiper: Boolean = isWindows,
    val help: Boolean = false,
)

/** Throws [IllegalArgumentException] with a message for the user if [args] are invalid. */
internal fun parseArgs(args: Array<String>): Options {
    var options = Options()
    var i = 0
    while (i < args.size) {
        when (val arg = args[i++]) {
            "-h", "--help" -> options = options.copy(help = true)
            "--port" -> options = options.copy(port = parsePort(args.getOrNull(i++)))
            "--viiper" -> options = options.copy(viiper = true)
            else -> throw IllegalArgumentException("unknown option: $arg")
        }
    }
    return options
}

/** Throws [IllegalArgumentException] if [value] is missing or not a valid UDP port. */
internal fun parsePort(value: String?): Int {
    val port = requireNotNull(value) { "--port needs a value" }.toIntOrNull()
    require(port != null && port in 1..65535) { "invalid port: $value" }
    return port
}

@Volatile
private var running = true

fun main(args: Array<String>) {
    val options = try {
        parseArgs(args)
    } catch (e: IllegalArgumentException) {
        fail("${e.message}\n\n$USAGE", status = 2)
    }
    if (options.help) {
        println(USAGE)
        return
    }

    val socket = try {
        DatagramSocket(options.port)
    } catch (e: SocketException) {
        fail("Could not listen on UDP port ${options.port}: ${e.message}")
    }
    socket.use {
        try {
            if (options.viiper) {
                ViiperGamepad.create().use { run(socket, "VIIPER", it::update) }
            } else {
                VirtualGamepad.create().use { run(socket, it.devnode ?: "?", it::update) }
            }
        } catch (e: IllegalStateException) {
            fail(e.message ?: "Could not create the virtual gamepad")
        }
    }
    println("Stopped")
}

private fun run(socket: DatagramSocket, gamepad: String, update: (GamepadState) -> Unit) {
    val name = hostName()
    println("Listening on UDP port ${socket.localPort} as \"$name\". Virtual gamepad: $gamepad")
    stopOnShutdown(socket)
    serve(socket, name, update = update)
}

internal fun fail(message: String, status: Int = 1): Nothing {
    System.err.println("Error: $message")
    exitProcess(status)
}

/** The name of this PC, or an empty one. `InetAddress.getLocalHost()` could wait for the DNS. */
private fun hostName(): String = try {
    if (isWindows) System.getenv("COMPUTERNAME").orEmpty() else File("/proc/sys/kernel/hostname").readText().trim()
} catch (e: IOException) {
    ""
}

/**
 * On Ctrl+C, closes the socket so receive() fails and the main thread leaves [serve], and waits
 * for it to destroy the device. The device is never touched from two threads.
 */
private fun stopOnShutdown(socket: DatagramSocket) {
    val mainThread = Thread.currentThread()
    Runtime.getRuntime().addShutdownHook(
        Thread {
            running = false
            socket.close()
            mainThread.join(1000)
        },
    )
}

/**
 * Passes the states of the engaged client to [update], and answers discovery queries with [name].
 * Runs until the process is stopped.
 */
internal fun serve(
    socket: DatagramSocket,
    name: String,
    session: ClientSession = ClientSession(),
    update: (GamepadState) -> Unit,
) {
    val buffer = ByteArray(RECEIVE_BUFFER_SIZE)
    val datagram = DatagramPacket(buffer, buffer.size)
    socket.soTimeout = POLL_MILLIS

    while (running) {
        datagram.length = buffer.size
        val received = try {
            socket.receive(datagram)
            true
        } catch (e: SocketTimeoutException) {
            false
        } catch (e: SocketException) {
            if (!running) break
            throw e
        }

        // Expire before accepting: a packet after the timeout re-engages with any seq.
        val now = System.nanoTime()
        if (session.expire(now)) {
            update(GamepadState.NEUTRAL)
            println("Client timed out")
        }
        if (!received) continue

        val sender = datagram.socketAddress
        val nonce = Discovery.decodeQuery(buffer, datagram.length)
        if (nonce != null) {
            answer(socket, sender, DiscoveryReply(nonce, session.statusFor(sender), name))
            continue
        }

        val packet = Protocol.decode(buffer, datagram.length) ?: continue
        val wasIdle = session.client == null
        val state = session.accept(sender, packet, now) ?: continue
        if (wasIdle) println("Client connected: ${session.client}")
        update(state)
    }
}

/**
 * A reply that cannot be sent is dropped, and whoever asked will ask again. It must not stop the
 * server: anyone can send a query that has no answer, for example with 0 as its source port.
 */
private fun answer(socket: DatagramSocket, sender: SocketAddress, reply: DiscoveryReply) {
    val bytes = Discovery.encodeReply(reply)
    try {
        socket.send(DatagramPacket(bytes, bytes.size, sender))
    } catch (e: IOException) {
        // Dropped.
    }
}
