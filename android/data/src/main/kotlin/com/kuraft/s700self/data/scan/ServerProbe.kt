package com.kuraft.s700self.data.scan

import com.kuraft.s700self.domain.connection.FoundServer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** Asks one address whether it is a register server, by its `/v1/healthz` answer. */
class ServerProbe(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .readTimeout(READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .callTimeout(CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .retryOnConnectionFailure(false)
        .build(),
) {
    private val json = Json { ignoreUnknownKeys = true }

    fun probe(host: String, port: Int): FoundServer? = runCatching {
        val url = HttpUrl.Builder().scheme("http").host(host).port(port).addPathSegments("v1/healthz").build()
        http.newCall(Request.Builder().url(url).build()).execute().use { res ->
            if (!res.isSuccessful) return null
            val health = json.decodeFromString<Health>(res.body?.string().orEmpty())
            if (health.service != SERVICE) return null
            FoundServer(health.name.ifBlank { host }, host, port)
        }
    }.getOrNull()

    @Serializable
    private data class Health(val service: String = "", val name: String = "")

    private companion object {
        const val SERVICE = "s700self"
        const val CONNECT_TIMEOUT_MS = 500L
        const val READ_TIMEOUT_MS = 1_000L
        const val CALL_TIMEOUT_MS = 2_000L
    }
}
