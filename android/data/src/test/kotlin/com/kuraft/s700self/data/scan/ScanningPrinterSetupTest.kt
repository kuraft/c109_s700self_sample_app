package com.kuraft.s700self.data.scan

import com.kuraft.s700self.domain.connection.FoundPrinter
import com.kuraft.s700self.domain.connection.PaperWidth
import com.kuraft.s700self.domain.connection.PrinterSettings
import com.kuraft.s700self.domain.connection.PrinterSetup
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException

class ScanningPrinterSetupTest {
    private val subnet = { Subnet.of(byteArrayOf(192.toByte(), 168.toByte(), 8, 222.toByte()), 24) }

    @Test
    fun addsScannedPrintersToServerOnes() = runTest {
        val server = FakeSetup(found = listOf(FoundPrinter("192.168.8.20:9100", "TM-m30III")))
        val setup = ScanningPrinterSetup(server, subnet) { host, port -> port == 9100 && host in setOf("192.168.8.20", "192.168.8.233") }

        val found = setup.find()

        assertEquals(
            listOf(FoundPrinter("192.168.8.20:9100", "TM-m30III"), FoundPrinter("192.168.8.233:9100", ScanningPrinterSetup.SCANNED_NAME)),
            found,
        )
    }

    @Test
    fun serverFailureIsHiddenWhenTheScanFindsOne() = runTest {
        val setup = ScanningPrinterSetup(FakeSetup(error = IOException("down")), subnet) { host, _ -> host == "192.168.8.233" }

        assertEquals(listOf("192.168.8.233:9100"), setup.find().map { it.address })
    }

    @Test(expected = IOException::class)
    fun serverFailureIsReportedWhenNothingIsFound() = runTest {
        ScanningPrinterSetup(FakeSetup(error = IOException("down")), subnet) { _, _ -> false }.find()
    }

    private class FakeSetup(private val found: List<FoundPrinter> = emptyList(), private val error: Exception? = null) : PrinterSetup {
        override suspend fun find(): List<FoundPrinter> = error?.let { throw it } ?: found
        override suspend fun settings() = PrinterSettings(null, null)
        override suspend fun select(address: String) = Unit
        override suspend fun selectPaperWidth(width: PaperWidth) = Unit
    }
}
