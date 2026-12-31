package com.kuraft.s700self.data.server

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.io.IOException

class ServerClientTest {
    private val server = MockWebServer()

    @Before
    fun setUp() = server.start()

    @After
    fun tearDown() = server.shutdown()

    @Test
    fun fetchConnectionTokenReturnsSecret() = runTest {
        server.enqueue(MockResponse().setBody("""{"secret":"pst_test_1"}"""))

        val secret = ServerClient(server.url("/").toString()).fetchConnectionToken()

        assertEquals("pst_test_1", secret)
        val recorded = server.takeRequest()
        assertEquals("POST", recorded.method)
        assertEquals("/v1/terminal/connection-token", recorded.requestUrl!!.encodedPath)
    }

    @Test(expected = IOException::class)
    fun fetchConnectionTokenFailsOnServerError() = runTest {
        server.enqueue(MockResponse().setResponseCode(502).setBody("""{"error":"x"}"""))

        ServerClient(server.url("/").toString()).fetchConnectionToken()
    }
}
