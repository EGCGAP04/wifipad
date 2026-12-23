package io.github.egcgap04.wifipad.server

import io.github.egcgap04.wifipad.protocol.Discovery
import io.github.egcgap04.wifipad.protocol.DiscoveryReply
import io.github.egcgap04.wifipad.protocol.GamepadState
import io.github.egcgap04.wifipad.protocol.Protocol
import io.github.egcgap04.wifipad.protocol.ServerStatus
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/** Runs the server loop on a local socket, without the virtual gamepad. */
class ServeTest {
    private val loopback = InetAddress.getLoopbackAddress()
    private val sockets = mutableListOf<DatagramSocket>()
    private val states = LinkedBlockingQueue<GamepadState>()
    private val pressed = GamepadState(buttons = GamepadState.A)

    // For the tests that need a client that stays engaged, however slow the machine is.
    private val never = ClientSession(timeoutNanos = Long.MAX_VALUE)

    @AfterTest
    fun closeSockets() = sockets.forEach { it.close() }

    private fun startServer(
        socket: DatagramSocket = DatagramSocket(0, loopback),
        name: String = "my-pc",
        session: ClientSession = ClientSession(),
    ): InetSocketAddress {
        sockets += socket
        thread(isDaemon = true) {
            try {
                serve(socket, name, session) { states += it }
            } catch (e: SocketException) {
                // The test closed the socket. If it was an error, the server stops answering.
            }
        }
        return InetSocketAddress(loopback, socket.localPort)
    }

    private inner class Client(private val server: InetSocketAddress) {
        private val socket = DatagramSocket(0, loopback).apply { soTimeout = 5000 }.also { sockets += it }

        fun send(bytes: ByteArray) = socket.send(DatagramPacket(bytes, bytes.size, server))

        fun play(state: GamepadState, seq: UInt) = send(Protocol.encode(state, seq))

        fun receive(): DiscoveryReply {
            val datagram = DatagramPacket(ByteArray(RECEIVE_BUFFER_SIZE), RECEIVE_BUFFER_SIZE)
            socket.receive(datagram)
            assertEquals(server, datagram.socketAddress, "answers from the port it listens on")
            return assertNotNull(Discovery.decodeReply(datagram.data, datagram.length))
        }

        fun ask(nonce: UInt): DiscoveryReply {
            send(Discovery.encodeQuery(nonce))
            return receive()
        }
    }

    private fun nextState(): GamepadState? = states.poll(5, TimeUnit.SECONDS)

    @Test
    fun `answers with its name and the nonce of the query`() {
        val client = Client(startServer(name = "my-pc"))
        assertEquals(DiscoveryReply(7u, ServerStatus.FREE, "my-pc"), client.ask(7u))
        assertEquals(DiscoveryReply(8u, ServerStatus.FREE, "my-pc"), client.ask(8u), "asking does not engage")
    }

    @Test
    fun `answers everyone while a client is engaged`() {
        val server = startServer(session = never)
        val phone = Client(server)
        val other = Client(server)
        phone.play(pressed, seq = 1u)
        assertEquals(pressed, nextState())

        assertEquals(ServerStatus.YOURS, phone.ask(1u).status)
        assertEquals(ServerStatus.BUSY, other.ask(2u).status)

        // The queries did not disturb who is playing, nor its seq.
        phone.play(GamepadState.NEUTRAL, seq = 2u)
        assertEquals(GamepadState.NEUTRAL, nextState())
    }

    @Test
    fun `ignores another client and old packets`() {
        val server = startServer(session = never)
        val phone = Client(server)
        phone.play(pressed, seq = 5u)
        assertEquals(pressed, nextState())

        Client(server).play(GamepadState(buttons = GamepadState.B), seq = 6u)
        phone.play(GamepadState(buttons = GamepadState.X), seq = 4u)
        val next = GamepadState(buttons = GamepadState.Y)
        phone.play(next, seq = 7u)
        assertEquals(next, nextState(), "the ones in between changed nothing")
    }

    @Test
    fun `releases everything when the client goes silent`() {
        val phone = Client(startServer())
        phone.play(pressed, seq = 1u)
        assertEquals(pressed, nextState())
        // Much less than nextState() waits: the spec says 250 ms, and nothing else wakes up the server.
        assertEquals(GamepadState.NEUTRAL, states.poll(1, TimeUnit.SECONDS))
        assertEquals(ServerStatus.FREE, phone.ask(1u).status)
    }

    @Test
    fun `queries do not keep the client engaged`() {
        val phone = Client(startServer())
        phone.play(pressed, seq = 1u)
        assertEquals(pressed, nextState())

        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (states.isEmpty() && System.nanoTime() < deadline) {
            phone.ask(1u)
            Thread.sleep(20)
        }
        assertEquals(GamepadState.NEUTRAL, states.poll(), "times out even though it keeps asking")
        assertEquals(ServerStatus.FREE, phone.ask(2u).status)
    }

    @Test
    fun `only answers queries`() {
        val client = Client(startServer())
        client.send(Discovery.encodeReply(DiscoveryReply(1u, ServerStatus.FREE, "another server")))
        client.send(Discovery.encodeQuery(2u).copyOf(41))
        client.send(Discovery.encodeQuery(3u).copyOf(43))
        client.send(Protocol.encode(GamepadState.NEUTRAL, seq = 4u))
        assertEquals(5u, client.ask(5u).nonce, "the first answer is for the only valid query")
    }

    @Test
    fun `keeps running if a reply cannot be sent`() {
        val failing = object : DatagramSocket(0, loopback) {
            @Volatile
            var failures = 0

            override fun send(packet: DatagramPacket) {
                if (failures++ == 0) throw SocketException("Network is unreachable")
                super.send(packet)
            }
        }
        val client = Client(startServer(failing))
        client.send(Discovery.encodeQuery(1u))
        assertEquals(2u, client.ask(2u).nonce, "the first reply was lost")
    }

    @Test
    fun `discover finds the servers that answer`() {
        val free = startServer(name = "free")
        val busy = startServer(name = "busy", session = never)
        Client(busy).play(pressed, seq = 1u)
        assertEquals(pressed, nextState())
        val nobody = InetSocketAddress(loopback, DatagramSocket(0, loopback).use { it.localPort })

        val servers = discover(listOf(free, nobody, busy), rounds = 2, roundMillis = 300)
        assertEquals(setOf<Any>(free, busy), servers.keys)
        assertEquals("free" to ServerStatus.FREE, servers.getValue(free).let { it.name to it.status })
        assertEquals("busy" to ServerStatus.BUSY, servers.getValue(busy).let { it.name to it.status })
    }

    @Test
    fun `discover ignores replies to other queries`() {
        val socket = DatagramSocket(0, loopback).also { sockets += it }
        thread(isDaemon = true) {
            val datagram = DatagramPacket(ByteArray(RECEIVE_BUFFER_SIZE), RECEIVE_BUFFER_SIZE)
            try {
                while (true) {
                    datagram.length = RECEIVE_BUFFER_SIZE
                    socket.receive(datagram)
                    val nonce = assertNotNull(Discovery.decodeQuery(datagram.data, datagram.length))
                    val bytes = Discovery.encodeReply(DiscoveryReply(nonce + 1u, ServerStatus.FREE, "fake"))
                    socket.send(DatagramPacket(bytes, bytes.size, datagram.socketAddress))
                }
            } catch (e: SocketException) {
                // The test closed the socket.
            }
        }
        val target = InetSocketAddress(loopback, socket.localPort)
        assertEquals(emptyMap(), discover(listOf(target), rounds = 1, roundMillis = 300))
    }
}
