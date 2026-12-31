package com.kuraft.s700self.data.scan

import com.kuraft.s700self.domain.connection.FoundPrinter
import com.kuraft.s700self.domain.connection.PrinterSetup
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Adds the reader's own scan of the raw printing port to what the register server finds.
 * The server looks for printers with an SNMP broadcast, which does not leave a rootless Docker
 * container, so on such a server it finds nothing; a TCP connect from the reader still works.
 */
class ScanningPrinterSetup(
    private val server: PrinterSetup,
    private val subnet: () -> Subnet?,
    private val isOpen: (host: String, port: Int) -> Boolean = ::portOpen,
) : PrinterSetup by server {
    override suspend fun find(): List<FoundPrinter> = coroutineScope {
        val fromServer = async {
            try {
                Result.success(server.find())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
        val scanned = async { scan(subnet()?.hosts().orEmpty()) }
        val listed = fromServer.await()
        val found = scanned.await()
        // Only report a failure when neither way found anything.
        if (found.isEmpty()) listed.getOrThrow()
        (listed.getOrDefault(emptyList()) + found).distinctBy { it.address }
    }

    internal suspend fun scan(hosts: List<String>): List<FoundPrinter> = withContext(Dispatchers.IO) {
        val limit = Semaphore(PARALLEL_PROBES)
        hosts.map { host -> async { limit.withPermit { host.takeIf { isOpen(it, PRINTER_PORT) } } } }
            .awaitAll()
            .filterNotNull()
            .map { FoundPrinter("$it:$PRINTER_PORT", SCANNED_NAME) }
    }

    companion object {
        const val PRINTER_PORT = 9100
        const val SCANNED_NAME = "LAN のプリンター"
        private const val PARALLEL_PROBES = 32
        private const val CONNECT_TIMEOUT_MS = 500

        private fun portOpen(host: String, port: Int): Boolean = runCatching {
            Socket().use { it.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS) }
        }.isSuccess
    }
}
