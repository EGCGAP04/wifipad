package io.github.egcgap04.wifipad.app

import io.github.egcgap04.wifipad.protocol.GamepadState
import io.github.egcgap04.wifipad.protocol.Protocol
import io.github.egcgap04.wifipad.protocol.ServerStatus
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Why the gamepad does not reach the PC. */
enum class ConnectionProblem {
    /** The PC does not answer: wrong address, another network, or the server is not running. */
    NO_ANSWER,

    /** The PC is taking the gamepad of another client. */
    BUSY,
}

/**
 * Sends the latest [state] to the server every [PERIOD_MS] until cancelled, and then a neutral
 * state so nothing stays pressed. States are never queued: each packet carries the current one.
 *
 * Meanwhile, it asks the server how it is going and reports it in [problem].
 */
class UdpSender(
    /** A dotted IPv4 address, as returned by [ConnectionSettings.parseHost]. */
    private val host: String,
    private val port: Int,
    private val state: StateFlow<GamepadState>,
    private val queryPeriodMs: Long = ServerSearch.PERIOD_MS,
    private val answerTimeoutMs: Long = ServerList.TIMEOUT_MS,
) {
    private val mutableProblem = MutableStateFlow<ConnectionProblem?>(null)

    /** What is wrong with the connection, or null if nothing is, or it is too soon to know. */
    val problem: StateFlow<ConnectionProblem?> = mutableProblem.asStateFlow()

    /**
     * Each run uses a new socket, so the server sees a new client: it accepts any `seq` once the
     * previous client times out (250 ms), and `seq` can start over from 0.
     */
    suspend fun run(): Unit = withContext(Dispatchers.IO) {
        // An IPv4 literal is parsed, not looked up: no DNS.
        val server = InetSocketAddress(InetAddress.getByName(host), port)
        var seq = 0u
        DatagramSocket().use { socket ->
            launch { watch(socket, server) }

            fun send(state: GamepadState) {
                val bytes = Protocol.encode(state, seq++)
                try {
                    socket.send(DatagramPacket(bytes, bytes.size, server))
                } catch (e: IOException) {
                    // No network right now (Wi-Fi off or switching): the next packet tries again.
                }
            }
            try {
                while (true) {
                    send(state.value)
                    delay(PERIOD_MS)
                }
            } finally {
                // send() does not suspend, so it still runs after cancellation.
                send(GamepadState.NEUTRAL)
            }
        }
    }

    /** Asks from the [socket] of the gamepad: that is how the server tells this client from others. */
    private suspend fun watch(socket: DatagramSocket, server: InetSocketAddress): Unit = coroutineScope {
        mutableProblem.value = null
        val search = ServerSearch(queryPeriodMs, answerTimeoutMs) { listOf(server) }
        launch { search.run(socket) }
        // No answer yet is not a problem until some queries are lost.
        withTimeoutOrNull(answerTimeoutMs) { search.servers.first { it.isNotEmpty() } }
        search.servers.collect { servers ->
            mutableProblem.value = when {
                servers.isEmpty() -> ConnectionProblem.NO_ANSWER
                servers.any { it.status == ServerStatus.BUSY } -> ConnectionProblem.BUSY
                else -> null
            }
        }
    }

    companion object {
        /** ~60 Hz, as `docs/protocol.md` asks. */
        const val PERIOD_MS = 16L
    }
}
