package io.github.egcgap04.wifipad.app

import io.github.egcgap04.wifipad.protocol.Discovery
import io.github.egcgap04.wifipad.protocol.DiscoveryReply
import io.github.egcgap04.wifipad.protocol.ServerStatus
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.SocketException
import java.net.SocketTimeoutException
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/** A PC that answers to the discovery. [name] may be empty. */
data class FoundServer(val address: ConnectionSettings, val name: String, val status: ServerStatus)

/**
 * The client side of the discovery (`docs/protocol.md`): asks every address in [targets] once per
 * second, and keeps in [servers] the ones that answer.
 */
class ServerSearch(
    private val periodMs: Long = PERIOD_MS,
    timeoutMs: Long = ServerList.TIMEOUT_MS,
    /** Called before each round, from a background thread: the networks can change at any time. */
    private val targets: () -> Collection<InetSocketAddress>,
) {
    private val list = ServerList(timeoutMs)
    private val mutableServers = MutableStateFlow(emptyList<FoundServer>())

    /** The servers that are answering now, in the order they were found. */
    val servers: StateFlow<List<FoundServer>> = mutableServers.asStateFlow()

    /**
     * Searches until cancelled. The caller closes [socket], which can be shared with other senders,
     * but not connected: an answer can come from another address of the PC.
     */
    suspend fun run(socket: DatagramSocket): Unit = withContext(Dispatchers.IO) {
        val nonce = Random.nextInt().toUInt()
        val query = Discovery.encodeQuery(nonce)
        // One byte more than a reply, so longer datagrams are not truncated to a valid size.
        val buffer = ByteArray(Discovery.MESSAGE_SIZE + 1)
        val datagram = DatagramPacket(buffer, buffer.size)
        // Each visit to the gamepad uses a new socket, and the server takes a moment to release the
        // last one. Asking before that, this same phone would look like another client.
        delay(SERVER_RELEASE_MS)

        while (true) {
            for (target in targets()) {
                try {
                    socket.send(DatagramPacket(query, query.size, target))
                } catch (e: IOException) {
                    // One network failing is no reason to skip the others. The next round tries again.
                }
            }
            val nextRound = System.nanoTime() + periodMs * NANOS_PER_MS
            while (System.nanoTime() - nextRound < 0) {
                ensureActive()
                datagram.length = buffer.size
                try {
                    // Cancelling does not interrupt receive(), so it wakes up often to notice.
                    socket.soTimeout = POLL_MS
                    socket.receive(datagram)
                    val reply = Discovery.decodeReply(buffer, datagram.length)
                    if (reply != null && reply.nonce == nonce) {
                        list.add(datagram.socketAddress as InetSocketAddress, reply, System.nanoTime())
                    }
                } catch (e: SocketTimeoutException) {
                    // Nobody answered for now.
                } catch (e: IOException) {
                    // No network, or the socket was closed. It could fail again at once: do not spin.
                    delay(POLL_MS.toLong())
                }
                mutableServers.value = list.current(System.nanoTime())
            }
        }
    }

    companion object {
        /** The spec allows one query per second to each address. */
        const val PERIOD_MS = 1000L

        private const val POLL_MS = 100

        /** A bit more than the server timeout (250 ms). */
        private const val SERVER_RELEASE_MS = 350L
    }
}

/**
 * The servers that answered in the last [timeoutMs], one per address: a PC that shares two networks
 * with the phone shows up twice. Times are `System.nanoTime()` values, so it can be tested without
 * a clock.
 */
class ServerList(private val timeoutMs: Long = TIMEOUT_MS) {
    private class Entry(val server: FoundServer, val seenAt: Long)

    private val entries = LinkedHashMap<InetSocketAddress, Entry>()

    /** A server that was already there keeps its place, so the list does not move under the finger. */
    fun add(sender: InetSocketAddress, reply: DiscoveryReply, now: Long) {
        if (sender !in entries && entries.size >= MAX_SERVERS) return
        val address = ConnectionSettings(sender.address.hostAddress.orEmpty(), sender.port)
        entries[sender] = Entry(FoundServer(address, reply.name, reply.status), now)
    }

    fun current(now: Long): List<FoundServer> {
        entries.values.removeAll { now - it.seenAt >= timeoutMs * NANOS_PER_MS }
        return entries.values.map { it.server }
    }

    companion object {
        /** Three queries in a row without an answer, as Wi-Fi can lose some. */
        const val TIMEOUT_MS = 3500L

        /** More than any home has: a device flooding the network with answers cannot fill the screen. */
        const val MAX_SERVERS = 20
    }
}

/** The broadcast address of each local network of the phone: Wi-Fi, hotspot, USB tethering... */
fun broadcastAddresses(): Set<InetAddress> = try {
    NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
        // Mobile data also reports a broadcast address, but it does not support multicast.
        .filter { it.isUp && !it.isLoopback && !it.isPointToPoint && it.supportsMulticast() }
        .flatMap { it.interfaceAddresses }
        .mapNotNullTo(LinkedHashSet()) { it.broadcast }
} catch (e: SocketException) {
    emptySet() // A network went away in the middle. The next round tries again.
} catch (e: NullPointerException) {
    emptySet() // A documented bug of getNetworkInterfaces() before Android 12.
}

private const val NANOS_PER_MS = 1_000_000L
