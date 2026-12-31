package com.kuraft.s700self.data.nsd

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import com.kuraft.s700self.domain.connection.FoundServer
import com.kuraft.s700self.domain.connection.ServerFinder
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.net.Inet4Address
import kotlin.coroutines.resume

class NsdServerFinder(context: Context) : ServerFinder {
    private val nsd = context.getSystemService(NsdManager::class.java)

    // Before Android 14, NsdManager rejects a second resolve while one is active (FAILURE_ALREADY_ACTIVE),
    // and FollowServer and the connections screen discover at the same time.
    private val resolving = Mutex()

    override fun find(): Flow<List<FoundServer>> = callbackFlow {
        val events = Channel<Event>(Channel.UNLIMITED)
        val listener = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(info: NsdServiceInfo) {
                events.trySend(Event.Found(info))
            }

            override fun onServiceLost(info: NsdServiceInfo) {
                events.trySend(Event.Lost(info.serviceName))
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                close(IOException("nsd discovery failed: $errorCode"))
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            override fun onDiscoveryStarted(serviceType: String) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit
        }
        launch {
            val found = LinkedHashMap<String, FoundServer>()
            send(emptyList())
            for (event in events) {
                when (event) {
                    is Event.Found -> found[event.info.serviceName] = resolve(event.info) ?: continue
                    is Event.Lost -> found.remove(event.name) ?: continue
                }
                send(found.values.toList())
            }
        }
        nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        awaitClose {
            events.close()
            runCatching { nsd.stopServiceDiscovery(listener) }
        }
    }

    private suspend fun resolve(info: NsdServiceInfo): FoundServer? = resolving.withLock { resolveOnce(info) }

    @Suppress("DEPRECATION")
    private suspend fun resolveOnce(info: NsdServiceInfo): FoundServer? = withTimeoutOrNull(RESOLVE_TIMEOUT_MS) {
        suspendCancellableCoroutine { cont ->
            val listener = object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    if (cont.isActive) cont.resume(null)
                }

                override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                    val host = serviceInfo.host as? Inet4Address
                    val server = host?.let { FoundServer(serviceInfo.serviceName, it.hostAddress.orEmpty(), serviceInfo.port) }
                    if (cont.isActive) cont.resume(server)
                }
            }
            nsd.resolveService(info, listener)
            cont.invokeOnCancellation {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    runCatching { nsd.stopServiceResolution(listener) }
                }
            }
        }
    }

    private sealed interface Event {
        data class Found(val info: NsdServiceInfo) : Event
        data class Lost(val name: String) : Event
    }

    private companion object {
        const val SERVICE_TYPE = "_s700self._tcp"
        const val RESOLVE_TIMEOUT_MS = 10_000L
    }
}
