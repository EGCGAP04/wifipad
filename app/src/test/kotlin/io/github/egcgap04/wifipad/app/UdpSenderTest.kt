package io.github.egcgap04.wifipad.app

import io.github.egcgap04.wifipad.protocol.Discovery
import io.github.egcgap04.wifipad.protocol.DiscoveryReply
import io.github.egcgap04.wifipad.protocol.GamepadState
import io.github.egcgap04.wifipad.protocol.Packet
import io.github.egcgap04.wifipad.protocol.Protocol
import io.github.egcgap04.wifipad.protocol.ServerStatus
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketAddress
import java.net.SocketTimeoutException
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield

class UdpSenderTest {
    private val receiver = DatagramSocket(0, InetAddress.getLoopbackAddress()).apply {
        soTimeout = 1000
    }
    private val state = MutableStateFlow(GamepadState.NEUTRAL)
    private val received = mutableListOf<Packet>()
    private val clients = mutableSetOf<SocketAddress>()

    /** How to answer to the discovery queries; null to ignore them. */
    private var status: ServerStatus? = null

    @AfterTest
    fun closeReceiver() = receiver.close()

    private fun sender(answerTimeoutMs: Long = 600) =
        UdpSender("127.0.0.1", receiver.localPort, state, queryPeriodMs = 100, answerTimeoutMs)

    /** Returns the next gamepad packet, and answers the queries that come before it. */
    private fun receive(): Packet {
        val buffer = ByteArray(Discovery.MESSAGE_SIZE + 1)
        val datagram = DatagramPacket(buffer, buffer.size)
        while (true) {
            receiver.receive(datagram)
            clients += datagram.socketAddress
            val nonce = Discovery.decodeQuery(buffer, datagram.length)
            if (nonce == null) return assertNotNull(Protocol.decode(buffer, datagram.length)).also { received += it }
            status?.let {
                val reply = Discovery.encodeReply(DiscoveryReply(nonce, it, "pc"))
                receiver.send(DatagramPacket(reply, reply.size, datagram.socketAddress))
            }
        }
    }

    private fun receiveUntil(expected: GamepadState) {
        do {
            val packet = receive()
        } while (packet.state != expected)
    }

    /** Reads what is left after the sender stopped and returns the last packet. */
    private fun drain(): Packet {
        receiver.soTimeout = 200
        try {
            while (true) receive()
        } catch (e: SocketTimeoutException) {
            return received.last()
        }
    }

    private fun assertSeqFromZero() {
        received.forEachIndexed { i, packet -> assertEquals(i.toUInt(), packet.seq) }
    }

    @Test
    fun `sends the latest state and a neutral one when cancelled`() = runBlocking {
        // Not on runBlocking's thread: receive() blocks it.
        val job = launch(Dispatchers.IO) { sender().run() }
        receiveUntil(GamepadState.NEUTRAL)
        val pressed = GamepadState(buttons = GamepadState.A, lx = 16383, ly = -32767)
        state.value = pressed
        receiveUntil(pressed)
        repeat(3) { assertEquals(pressed, receive().state) }

        job.cancelAndJoin()
        assertEquals(GamepadState.NEUTRAL, drain().state)
        assertSeqFromZero()
    }

    @Test
    fun `sends about 60 packets per second`() = runBlocking {
        val job = launch(Dispatchers.IO) { sender().run() }
        receive()
        val start = System.nanoTime()
        repeat(30) { receive() }
        val millis = (System.nanoTime() - start) / 1_000_000
        job.cancelAndJoin()
        // 30 periods of 16 ms are 480 ms, but this machine may be busy.
        assertTrue(millis in 240..1500, "$millis ms")
    }

    /** Keeps the receiver working until the sender reports [problem]. */
    private suspend fun UdpSender.receiveUntil(problem: ConnectionProblem?) = withTimeout(5000) {
        while (this@receiveUntil.problem.value != problem) {
            receive()
            yield() // Lets the timeout stop the loop.
        }
    }

    @Test
    fun `reports if the PC does not answer or is busy`() = runBlocking {
        val sender = sender()
        val job = launch(Dispatchers.IO) { sender.run() }
        sender.receiveUntil(ConnectionProblem.NO_ANSWER)
        status = ServerStatus.BUSY
        sender.receiveUntil(ConnectionProblem.BUSY)
        status = ServerStatus.YOURS
        sender.receiveUntil(null)
        status = null
        sender.receiveUntil(ConnectionProblem.NO_ANSWER)
        job.cancelAndJoin()

        assertEquals(1, clients.size, "the queries and the state use the same socket")
        drain()
        assertSeqFromZero()
    }

    @Test
    fun `reports no problem before the first answer, also in the next run`() = runBlocking {
        status = ServerStatus.BUSY
        val sender = sender(answerTimeoutMs = 2000)
        val problems = mutableListOf<ConnectionProblem?>()
        val collector = launch(Dispatchers.IO) { sender.problem.collect { problems += it } }
        repeat(2) {
            val job = launch(Dispatchers.IO) { sender.run() }
            withTimeout(5000) { sender.problem.first { it == null } }
            sender.receiveUntil(ConnectionProblem.BUSY)
            job.cancelAndJoin()
        }
        collector.cancelAndJoin()
        assertEquals(listOf(null, ConnectionProblem.BUSY, null, ConnectionProblem.BUSY), problems)
    }
}
