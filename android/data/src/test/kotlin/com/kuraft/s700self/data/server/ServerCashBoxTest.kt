package com.kuraft.s700self.data.server

import com.kuraft.s700self.domain.cashbox.CashBoxStatus
import com.kuraft.s700self.domain.cashbox.CashInventory
import com.kuraft.s700self.domain.money.Yen
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.io.IOException

class ServerCashBoxTest {
    private val server = MockWebServer()
    private lateinit var box: ServerCashBox

    @Before
    fun setUp() {
        server.start()
        box = ServerCashBox(ServerClient(server.url("/").toString()))
    }

    @After
    fun tearDown() = server.shutdown()

    private fun respond(code: Int, body: String) =
        server.enqueue(MockResponse().setResponseCode(code).setBody(body))

    @Test
    fun statusReadsInventoryAndLostControl() = runTest {
        respond(200, """{"online":true,"counts":{"1000":2},"total_yen":2000,"discrepancy":false,"control_lost":true}""")

        assertEquals(CashBoxStatus(CashInventory(mapOf(1000 to 2L), Yen(2000)), true), box.status())
        assertEquals("/v1/cash/status", server.takeRequest().requestUrl!!.encodedPath)
    }

    @Test
    fun takeControlPostsAndFailsOnError() = runTest {
        respond(200, """{"control":true}""")
        box.takeControl()
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/v1/cash/control", request.requestUrl!!.encodedPath)

        respond(502, """{"error":"cash_machine_unavailable"}""")
        val failed = runCatching { box.takeControl() }.exceptionOrNull()
        assertEquals(IOException::class, failed?.let { it::class })
    }
}
