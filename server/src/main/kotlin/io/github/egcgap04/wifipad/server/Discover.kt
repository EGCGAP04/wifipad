package io.github.egcgap04.wifipad.server

import io.github.egcgap04.wifipad.protocol.Discovery
import io.github.egcgap04.wifipad.protocol.DiscoveryReply
import io.github.egcgap04.wifipad.protocol.ServerStatus
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.SocketAddress
import java.net.SocketTimeoutException
import kotlin.random.Random

// Client side of the discovery, for `runFakeClient --discover`.

private const val ROUNDS = 3
private const val ROUND_MILLIS = 1000 // The spec allows one query per second to each address.

/** Prints the servers found on every local network, at the port of [known], and on [known] itself. */
internal fun listServers(known: InetSocketAddress) {
    val targets = broadcastAddresses().map { InetSocketAddress(it, known.port) } + known
    println("Asking ${targets.joinToString { it.text() }}")
    val servers = discover(targets)
    if (servers.isEmpty()) println("No servers found")
    for ((address, reply) in servers) {
        val status = when (reply.status) {
            ServerStatus.FREE -> "free"
            ServerStatus.YOURS -> "connected to this client"
            ServerStatus.BUSY -> "busy with another client"
        }
        println("${address.text()}  ${reply.name.ifEmpty { "(no name)" }}  $status")
    }
}

/**
 * Asks every target once per round and returns the last answer of each server, by its address. The
 * same server shows up more than once if it can be reached through several networks.
 */
internal fun discover(
    targets: Collection<InetSocketAddress>,
    rounds: Int = ROUNDS,
    roundMillis: Int = ROUND_MILLIS,
): Map<SocketAddress, DiscoveryReply> {
    val nonce = Random.nextInt().toUInt()
    val query = Discovery.encodeQuery(nonce)
    val servers = LinkedHashMap<SocketAddress, DiscoveryReply>()
    DatagramSocket().use { socket ->
        repeat(rounds) { round ->
            for (target in targets) {
                try {
                    socket.send(DatagramPacket(query, query.size, target))
                } catch (e: IOException) {
                    // One network failing is no reason to skip the others.
                    if (round == 0) System.err.println("Could not ask ${target.text()}: ${e.message}")
                }
            }
            socket.receiveFor(roundMillis) { sender, bytes, length ->
                val reply = Discovery.decodeReply(bytes, length)
                if (reply != null && reply.nonce == nonce) servers[sender] = reply
            }
        }
    }
    return servers
}

private inline fun DatagramSocket.receiveFor(millis: Int, onReceive: (SocketAddress, ByteArray, Int) -> Unit) {
    val buffer = ByteArray(RECEIVE_BUFFER_SIZE)
    val datagram = DatagramPacket(buffer, buffer.size)
    val deadline = System.nanoTime() + millis * 1_000_000L
    while (true) {
        val left = (deadline - System.nanoTime()) / 1_000_000
        if (left <= 0) return // A soTimeout of 0 would wait forever.
        soTimeout = left.toInt()
        datagram.length = buffer.size
        try {
            receive(datagram)
        } catch (e: SocketTimeoutException) {
            return
        }
        onReceive(datagram.socketAddress, buffer, datagram.length)
    }
}

/** The broadcast address of every active IPv4 network, without repeating it if two interfaces share one. */
private fun broadcastAddresses(): Set<InetAddress> =
    NetworkInterface.networkInterfaces().toList()
        .filter { it.isUp && !it.isLoopback }
        .flatMap { it.interfaceAddresses }
        .mapNotNullTo(LinkedHashSet()) { it.broadcast }

private fun SocketAddress.text(): String =
    if (this is InetSocketAddress) "$hostString:$port" else toString()
