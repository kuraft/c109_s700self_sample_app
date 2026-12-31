package com.kuraft.s700self.domain.connection

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerTest {
    private class FakeAddresses(initial: ServerAddress? = null) : ServerAddressRepository {
        val flow = MutableStateFlow(initial)
        override fun observe(): StateFlow<ServerAddress?> = flow
        override suspend fun save(address: ServerAddress) {
            flow.value = address
        }
        override suspend fun replace(expected: ServerAddress, address: ServerAddress) =
            flow.compareAndSet(expected, address)
    }

    @Test
    fun selectKeepsServiceName() = runTest {
        val repo = FakeAddresses()
        ChooseServer(repo).select(FoundServer("raspi", "192.168.1.10", 8000))
        assertEquals(ServerAddress("192.168.1.10", 8000, "raspi"), repo.flow.value)
    }

    @Test
    fun enterValidatesInput() = runTest {
        val repo = FakeAddresses()
        val choose = ChooseServer(repo)
        assertFalse(choose.enter(" ", 8000))
        assertFalse(choose.enter("http://x", 8000))
        assertFalse(choose.enter("192.168.1.10", 0))
        assertFalse(choose.enter("192.168.1.10:8000", 8000))
        assertFalse(choose.enter("my_pi", 8000))
        assertTrue(choose.enter(" 192.168.1.10 ", 8000))
        assertEquals(ServerAddress("192.168.1.10", 8000), repo.flow.value)
    }

    @Test
    fun followUpdatesMovedServer() = runTest {
        val repo = FakeAddresses(ServerAddress("192.168.1.10", 8000, "raspi"))
        val finder = object : ServerFinder {
            override fun find() = flowOf(
                listOf(FoundServer("other", "192.168.1.30", 8000)),
                listOf(FoundServer("raspi", "192.168.1.11", 8000)),
            )
        }
        FollowServer(finder, repo)()
        assertEquals(ServerAddress("192.168.1.11", 8000, "raspi"), repo.flow.value)
    }

    @Test
    fun followIgnoresManualAddress() = runTest {
        val repo = FakeAddresses(ServerAddress("192.168.1.10", 8000))
        val finder = object : ServerFinder {
            override fun find() = flowOf(listOf(FoundServer("raspi", "192.168.1.11", 8000)))
        }
        FollowServer(finder, repo)()
        assertEquals(ServerAddress("192.168.1.10", 8000), repo.flow.value)
    }
}
