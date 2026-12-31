package com.kuraft.s700self.data.server

import com.kuraft.s700self.domain.connection.FoundPrinter
import com.kuraft.s700self.domain.connection.PaperWidth
import com.kuraft.s700self.domain.connection.PrinterSettings
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class ServerPrinterSetupTest {
    private val server = MockWebServer()
    private lateinit var setup: ServerPrinterSetup

    @Before
    fun setUp() {
        server.start()
        setup = ServerPrinterSetup(ServerClient(server.url("/").toString()))
    }

    @After
    fun tearDown() = server.shutdown()

    @Test
    fun findListsPrinters() = runTest {
        server.enqueue(MockResponse().setBody("""{"printers":[{"addr":"192.168.1.20:9100","name":"TM-m30III"}]}"""))
        assertEquals(listOf(FoundPrinter("192.168.1.20:9100", "TM-m30III")), setup.find())
        assertEquals("/v1/printers", server.takeRequest().requestUrl!!.encodedPath)
    }

    @Test
    fun selectSendsAddress() = runTest {
        server.enqueue(MockResponse().setBody("""{"addr":"192.168.1.20:9100"}"""))
        setup.select("192.168.1.20:9100")
        val req = server.takeRequest()
        assertEquals("PUT", req.method)
        assertEquals("""{"addr":"192.168.1.20:9100"}""", req.body.readUtf8())
    }

    @Test
    fun selectPaperWidthSendsOnlyWidth() = runTest {
        server.enqueue(MockResponse().setBody("""{"addr":"192.168.1.20:9100","paper_width_mm":80}"""))
        setup.selectPaperWidth(PaperWidth.MM80)
        val req = server.takeRequest()
        assertEquals("PUT", req.method)
        assertEquals("""{"paper_width_mm":80}""", req.body.readUtf8())
    }

    @Test
    fun settingsReadDeviceAndPaperWidth() = runTest {
        server.enqueue(MockResponse().setBody("""{"device":"/dev/usb/lp0","paper_width_mm":58}"""))
        assertEquals(PrinterSettings("/dev/usb/lp0", PaperWidth.MM58), setup.settings())
        server.enqueue(MockResponse().setBody("""{"addr":"192.168.1.20:9100"}"""))
        assertEquals(PrinterSettings("192.168.1.20:9100", null), setup.settings())
    }
}
