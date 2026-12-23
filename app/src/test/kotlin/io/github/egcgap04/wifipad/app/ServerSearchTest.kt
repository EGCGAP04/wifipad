package io.github.egcgap04.wifipad.app

import io.github.egcgap04.wifipad.protocol.Discovery
import io.github.egcgap04.wifipad.protocol.DiscoveryReply
import io.github.egcgap04.wifipad.protocol.ServerStatus
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketAddress
import java.net.SocketTimeoutException
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

class ServerSearchTest {
    private val server = DatagramSocket(0, InetAddress.getLoopbackAddress()).apply { soTimeout = 2000 }
    private val address = InetSocketAddress(server.localAddress, server.localPort)
    @Volatile
    private var targets = listOf(address)
    private val search = ServerSearch(periodMs = PERIOD_MS, timeoutMs = 3 * PERIOD_MS) { targets }

    @AfterTest
    fun closeServer() = server.close()

    /** Runs the search in another thread during [block], because receive() blocks this one. */
    private fun searching(search: ServerSearch = this.search, block: suspend CoroutineScope.() -> Unit) = runBlocking {
        val job = launch(Dispatchers.IO) { DatagramSocket().use { search.run(it) } }
        try {
            withTimeout(10_000) { block() }
        } finally {
            job.cancelAndJoin()
        }
    }

    private fun receiveQuery(): Pair<UInt, SocketAddress> {
        val buffer = ByteArray(Discovery.MESSAGE_SIZE + 1)
        val datagram = DatagramPacket(buffer, buffer.size)
        server.receive(datagram)
        return assertNotNull(Discovery.decodeQuery(buffer, datagram.length)) to datagram.socketAddress
    }

    private fun send(bytes: ByteArray, to: SocketAddress) = server.send(DatagramPacket(bytes, bytes.size, to))

    private fun reply(nonce: UInt, name: String, status: ServerStatus = ServerStatus.FREE) =
        Discovery.encodeReply(DiscoveryReply(nonce, status, name))

    private fun found(name: String, status: ServerStatus = ServerStatus.FREE) =
        listOf(FoundServer(ConnectionSettings("127.0.0.1", server.localPort), name, status))

    @Test
    fun `asks once per second by default`() = searching(ServerSearch { targets }) {
        receiveQuery()
        val start = System.nanoTime()
        receiveQuery()
        val millis = (System.nanoTime() - start) / 1_000_000
        assertTrue(millis >= 800, "$millis ms") // Less than 1000, in case the first one was read late.
    }

    @Test
    fun `finds a server, follows its status and forgets it when it stops answering`() = searching {
        val (nonce, client) = receiveQuery()
        send(reply(nonce, "desk"), client)
        assertEquals(found("desk"), search.servers.first { it.isNotEmpty() })

        val (_, sameClient) = receiveQuery()
        assertEquals(client, sameClient)
        send(reply(nonce, "desk", ServerStatus.BUSY), client)
        search.servers.first { it == found("desk", ServerStatus.BUSY) }

        search.servers.first { it.isEmpty() }
    }

    @Test
    fun `ignores what is not an answer to its query`() = searching {
        val (nonce, client) = receiveQuery()
        send(reply(nonce + 1u, "other nonce"), client)
        send(reply(nonce, "too long") + 0, client)
        send(Discovery.encodeQuery(nonce), client)
        send(byteArrayOf(), client)
        // By the next query, it already read all of that.
        receiveQuery()
        assertEquals(emptyList(), search.servers.value)

        send(reply(nonce, "desk"), client)
        assertEquals(found("desk"), search.servers.first { it.isNotEmpty() })
    }

    @Test
    fun `asks once per period, also while there are answers`() = searching {
        val start = System.nanoTime()
        repeat(5) {
            val (nonce, client) = receiveQuery()
            repeat(3) { send(reply(nonce, "desk"), client) }
        }
        val elapsedMs = (System.nanoTime() - start) / 1_000_000
        assertTrue(elapsedMs >= 4 * PERIOD_MS - 20, "5 queries in $elapsedMs ms")
    }

    @Test
    fun `the first query waits for the server to release the last client`() {
        val start = System.nanoTime()
        searching { receiveQuery() }
        assertTrue(System.nanoTime() - start > 250_000_000, "the server timeout")
    }

    @Test
    fun `one address that fails does not stop the others`() {
        // Port 0 is not a valid destination, so this send throws.
        targets = listOf(InetSocketAddress(address.address, 0), address)
        searching { receiveQuery() }
    }

    @Test
    fun `a socket closed by someone else only ends the search when cancelled`() = runBlocking {
        // UdpSender closes the socket it shares, and that can be at any point of the search.
        val closed = DatagramSocket().apply { close() }
        val job = launch(Dispatchers.IO) { search.run(closed) }
        delay(500)
        assertTrue(job.isActive)
        job.cancelAndJoin()
    }

    @Test
    fun `asks the targets of each round`() = searching {
        receiveQuery()
        targets = emptyList()
        server.soTimeout = 3 * PERIOD_MS.toInt()
        assertFailsWith<SocketTimeoutException> { repeat(3) { receiveQuery() } }
        targets = listOf(address)
        receiveQuery()
    }

    private companion object {
        const val PERIOD_MS = 150L
    }
}
