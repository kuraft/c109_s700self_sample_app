package com.kuraft.s700self.data.scan

import android.content.Context
import android.net.ConnectivityManager
import com.kuraft.s700self.domain.connection.FoundServer
import com.kuraft.s700self.domain.connection.ServerFinder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.net.Inet4Address

/**
 * Finds the register server without multicast: asks every address of the reader's own /24 for
 * `/v1/healthz` on the server port. mDNS does not reach the reader on some Wi-Fi setups (mesh
 * access points that drop multicast between nodes), but plain unicast HTTP does.
 */
class LanScanServerFinder(
    private val subnet: () -> Subnet?,
    private val probe: ServerProbe = ServerProbe(),
    private val port: Int = DEFAULT_PORT,
    private val rescanMillis: Long = RESCAN_MS,
) : ServerFinder {
    constructor(context: Context) : this(subnet = { currentSubnet(context) })

    override fun find(): Flow<List<FoundServer>> = flow {
        emit(emptyList())
        while (true) {
            val hosts = subnet()?.hosts().orEmpty()
            emit(scan(hosts))
            delay(rescanMillis)
        }
    }.flowOn(Dispatchers.IO)

    internal suspend fun scan(hosts: List<String>): List<FoundServer> = coroutineScope {
        val limit = Semaphore(PARALLEL_PROBES)
        hosts.map { host -> async { limit.withPermit { probe.probe(host, port) } } }
            .awaitAll()
            .filterNotNull()
    }

    companion object {
        const val DEFAULT_PORT = 8000
        private const val RESCAN_MS = 60_000L
        private const val PARALLEL_PROBES = 32

        fun currentSubnet(context: Context): Subnet? {
            val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return null
            val network = connectivity.activeNetwork ?: return null
            val link = connectivity.getLinkProperties(network) ?: return null
            val address = link.linkAddresses.firstOrNull { it.address is Inet4Address } ?: return null
            return Subnet.of(address.address.address, address.prefixLength)
        }
    }
}

/** An IPv4 network to scan. Anything wider than a /24 is narrowed to the reader's own /24. */
data class Subnet(val self: Int, val prefixLength: Int) {
    fun hosts(): List<String> {
        val prefix = prefixLength.coerceIn(SMALLEST_PREFIX, 30)
        val mask = -1 shl (32 - prefix)
        val network = self and mask
        val size = 1 shl (32 - prefix)
        return (1 until size - 1)
            .map { network + it }
            .filter { it != self }
            .map { ip -> "${ip ushr 24 and 0xff}.${ip ushr 16 and 0xff}.${ip ushr 8 and 0xff}.${ip and 0xff}" }
    }

    companion object {
        private const val SMALLEST_PREFIX = 24

        fun of(address: ByteArray, prefixLength: Int): Subnet? {
            if (address.size != 4) return null
            val ip = address.fold(0) { acc, b -> (acc shl 8) or (b.toInt() and 0xff) }
            return Subnet(ip, prefixLength)
        }
    }
}
