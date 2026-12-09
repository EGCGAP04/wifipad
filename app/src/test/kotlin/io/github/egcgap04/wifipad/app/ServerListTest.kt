package io.github.egcgap04.wifipad.app

import io.github.egcgap04.wifipad.protocol.DiscoveryReply
import io.github.egcgap04.wifipad.protocol.ServerStatus
import java.net.InetAddress
import java.net.InetSocketAddress
import kotlin.test.Test
import kotlin.test.assertEquals

class ServerListTest {
    private val list = ServerList(timeoutMs = 100)
    private val desk = InetSocketAddress(InetAddress.getByName("192.168.0.10"), 7654)
    private val laptop = InetSocketAddress(InetAddress.getByName("192.168.0.11"), 7654)

    private fun add(sender: InetSocketAddress, name: String, atMs: Long, status: ServerStatus = ServerStatus.FREE) =
        list.add(sender, DiscoveryReply(nonce = 0u, status, name), atMs * 1_000_000)

    private fun found(host: String, name: String, status: ServerStatus) =
        FoundServer(ConnectionSettings(host, 7654), name, status)

    private fun current(atMs: Long) = list.current(atMs * 1_000_000)

    @Test
    fun `is empty until a server answers`() {
        assertEquals(emptyList(), current(0))
        add(desk, "desk", atMs = 10)
        assertEquals(listOf(found("192.168.0.10", "desk", ServerStatus.FREE)), current(10))
    }

    @Test
    fun `another answer updates the server in its place`() {
        add(desk, "desk", atMs = 0)
        add(laptop, "laptop", atMs = 0)
        add(desk, "renamed", atMs = 10, ServerStatus.BUSY)
        assertEquals(
            listOf(
                found("192.168.0.10", "renamed", ServerStatus.BUSY),
                found("192.168.0.11", "laptop", ServerStatus.FREE),
            ),
            current(10),
        )
    }

    @Test
    fun `PCs with the same name and servers on the same PC are different`() {
        add(desk, "pc", atMs = 0)
        add(laptop, "pc", atMs = 0)
        add(InetSocketAddress(desk.address, 7655), "pc", atMs = 0)
        assertEquals(3, current(0).size)
    }

    @Test
    fun `a server that stops answering goes away`() {
        add(desk, "desk", atMs = 0)
        add(laptop, "laptop", atMs = 0)
        add(laptop, "laptop", atMs = 60)
        assertEquals(listOf("desk", "laptop"), current(99).map { it.name })
        assertEquals(listOf("laptop"), current(100).map { it.name })
        assertEquals(emptyList(), current(160))

        add(desk, "desk", atMs = 200)
        assertEquals(listOf("desk"), current(200).map { it.name })
    }

    @Test
    fun `the times can be negative or wrap around`() {
        list.add(desk, DiscoveryReply(0u, ServerStatus.FREE, "desk"), Long.MAX_VALUE - 1)
        assertEquals(1, list.current(Long.MAX_VALUE).size)
        assertEquals(1, list.current(Long.MIN_VALUE).size)
        assertEquals(0, list.current(Long.MAX_VALUE - 1 + 100_000_000).size)
    }

    @Test
    fun `a flood of answers does not push out the servers that were there`() {
        add(desk, "desk", atMs = 0)
        for (port in 1..1000) add(InetSocketAddress(laptop.address, port), "flood", atMs = 0)
        assertEquals(ServerList.MAX_SERVERS, current(0).size)
        add(desk, "desk", atMs = 0, ServerStatus.BUSY)
        assertEquals(found("192.168.0.10", "desk", ServerStatus.BUSY), current(0).first())
    }
}
