package com.kuraft.s700self.data.server

import com.kuraft.s700self.domain.money.Yen
import com.kuraft.s700self.domain.payment.ChangeResult
import com.kuraft.s700self.domain.payment.DepositProgress
import com.kuraft.s700self.domain.payment.SettleResult
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

class ServerCashMachineTest {
    private val server = MockWebServer()
    private lateinit var machine: ServerCashMachine

    @Before
    fun setUp() {
        server.start()
        machine = ServerCashMachine(ServerClient(server.url("/").toString()))
    }

    @After
    fun tearDown() = server.shutdown()

    private fun respond(code: Int, body: String) =
        server.enqueue(MockResponse().setResponseCode(code).setBody(body))

    @Test
    fun progressMapsInsertedAmount() = runTest {
        respond(200, """{"active":true,"phase":"counting","inserted_yen":1500}""")

        assertEquals(DepositProgress(true, Yen(1500), null), machine.depositProgress())
        assertEquals("/v1/cash/deposit", server.takeRequest().requestUrl!!.encodedPath)
    }

    @Test
    fun settleSendsTotalAndKey() = runTest {
        respond(200, """{"received_yen":1000,"change_yen":240}""")

        val result = machine.settle(Yen(760), "k1")

        assertEquals(SettleResult.Settled(Yen(1000), Yen(240)), result)
        val request = server.takeRequest()
        assertEquals("/v1/cash/deposit/settle", request.requestUrl!!.encodedPath)
        val body = request.body.readUtf8()
        assertTrue(body.contains("\"total_yen\":760") && body.contains("\"idempotency_key\":\"k1\""))
    }

    @Test
    fun payChangeSendsAmountAndKey() = runTest {
        respond(200, """{"outcome":"ok","actual_yen":240}""")

        assertEquals(ChangeResult(Yen(240), true), machine.payChange(Yen(240), "k1"))
        val request = server.takeRequest()
        assertEquals("/v1/cash/change", request.requestUrl!!.encodedPath)
        val body = request.body.readUtf8()
        assertTrue(body.contains("\"amount_yen\":240") && body.contains("\"idempotency_key\":\"k1\""))
    }

    @Test
    fun payChangeWithDiscrepancyIsNotOk() = runTest {
        respond(200, """{"outcome":"ok","actual_yen":240,"discrepancy":true}""")

        assertEquals(ChangeResult(Yen(240), false), machine.payChange(Yen(240), "k"))
    }

    @Test
    fun payChangeAbortedIsNotOk() = runTest {
        respond(200, """{"outcome":"aborted","actual_yen":0}""")

        assertEquals(ChangeResult(Yen(0), false), machine.payChange(Yen(240), "k"))
    }

    @Test(expected = IOException::class)
    fun payChangeFailureThrows() = runTest {
        respond(502, """{"error":"cash_machine_unavailable"}""")

        machine.payChange(Yen(240), "k")
    }

    @Test
    fun insufficientReturnsReceived() = runTest {
        respond(409, """{"error":"insufficient","received_yen":500}""")

        assertEquals(SettleResult.Insufficient(Yen(500)), machine.settle(Yen(760), "k"))
    }

    @Test
    fun failedStageIsReported() = runTest {
        respond(502, """{"error":"settle_failed","stage":"end","received_yen":1000}""")

        assertEquals(SettleResult.Failed("end", Yen(1000), Yen(240)), machine.settle(Yen(760), "k"))
    }
}
