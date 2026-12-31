package com.kuraft.s700self.data.scan

import com.kuraft.s700self.domain.connection.FoundServer
import com.kuraft.s700self.domain.connection.ServerFinder
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class LanScanServerFinderTest {
    private val server = MockWebServer()

    @Before
    fun setUp() = server.start()

    @After
    fun tearDown() = server.shutdown()

    @Test
    fun subnetListsTheOwnSlash24WithoutSelf() {
        val hosts = Subnet.of(byteArrayOf(192.toByte(), 168.toByte(), 8, 222.toByte()), 24)!!.hosts()

        assertEquals(253, hosts.size)
        assertEquals("192.168.8.1", hosts.first())
        assertEquals("192.168.8.254", hosts.last())
        assert("192.168.8.222" !in hosts)
    }

    @Test
    fun widerSubnetIsNarrowedToSlash24() {
        val hosts = Subnet.of(byteArrayOf(10, 1, 2, 3), 16)!!.hosts()

        assertEquals(253, hosts.size)
        assertEquals("10.1.2.1", hosts.first())
    }

    @Test
    fun probeAcceptsTheRegisterServer() {
        server.enqueue(MockResponse().setBody("""{"status":"ok","service":"s700self","name":"raspi"}"""))

        val found = ServerProbe().probe(server.hostName, server.port)

        assertEquals(FoundServer("raspi", server.hostName, server.port), found)
    }

    @Test
    fun probeIgnoresOtherServices() {
        server.enqueue(MockResponse().setBody("""{"status":"ok"}"""))

        assertNull(ServerProbe().probe(server.hostName, server.port))
    }

    @Test
    fun probeIgnoresClosedPorts() {
        val port = server.port
        server.shutdown()

        assertNull(ServerProbe().probe("127.0.0.1", port))
    }

    @Test
    fun scanKeepsOnlyServers() = runTest {
        server.enqueue(MockResponse().setBody("""{"status":"ok","service":"s700self","name":"raspi"}"""))
        val finder = LanScanServerFinder(subnet = { null }, port = server.port)

        val found = finder.scan(listOf(server.hostName))

        assertEquals(listOf(FoundServer("raspi", server.hostName, server.port)), found)
    }

    @Test
    fun combinedFinderMergesByName() = runTest {
        val mdns = finderOf(listOf(FoundServer("raspi", "192.168.8.215", 8000)))
        val scan = finderOf(listOf(FoundServer("raspi", "192.168.8.215", 8000), FoundServer("other", "192.168.8.9", 8000)))
        val failing = object : ServerFinder {
            override fun find(): Flow<List<FoundServer>> = flow { throw java.io.IOException("nsd") }
        }

        val found = CombinedServerFinder(mdns, failing, scan).find().first { it.size == 2 }

        assertEquals(listOf("raspi", "other"), found.map { it.name })
    }

    private fun finderOf(list: List<FoundServer>) = object : ServerFinder {
        override fun find(): Flow<List<FoundServer>> = flowOf(list)
    }
}
