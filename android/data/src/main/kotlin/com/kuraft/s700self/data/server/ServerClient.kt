package com.kuraft.s700self.data.server

import com.kuraft.s700self.domain.connection.ServerAddress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

class ServerClient(
    private val address: () -> ServerAddress?,
    private val http: OkHttpClient = OkHttpClient(),
) {
    constructor(baseUrl: String) : this(address = fixed(baseUrl))

    internal val json = Json { ignoreUnknownKeys = true }
    private val slowHttp: OkHttpClient by lazy {
        http.newBuilder().readTimeout(SLOW_READ_TIMEOUT_SECONDS, TimeUnit.SECONDS).build()
    }

    suspend fun fetchConnectionToken(): String {
        val res = call("POST", "v1/terminal/connection-token", ByteArray(0).toRequestBody())
        if (res.code !in 200..299) throw IOException("connection token: HTTP ${res.code}")
        return json.decodeFromString<ConnectionTokenResponse>(res.body).secret
    }

    internal suspend fun call(method: String, path: String, body: RequestBody? = null, slow: Boolean = false): Response =
        withContext(Dispatchers.IO) {
            val base = address() ?: throw IOException("server address not set")
            val url = HttpUrl.Builder().scheme("http").host(base.host).port(base.port).addPathSegments(path).build()
            val request = Request.Builder()
                .url(url)
                .method(method, body)
                .build()
            (if (slow) slowHttp else http).newCall(request).execute().use { res ->
                Response(res.code, res.body?.string().orEmpty())
            }
        }

    internal fun jsonBody(text: String): RequestBody = text.toRequestBody(JSON)

    internal data class Response(val code: Int, val body: String)

    private companion object {
        fun fixed(baseUrl: String): () -> ServerAddress? {
            val url = baseUrl.toHttpUrl()
            val address = ServerAddress(url.host, url.port)
            return { address }
        }

        val JSON = "application/json".toMediaType()
        const val SLOW_READ_TIMEOUT_SECONDS = 120L
    }
}

@Serializable
private data class ConnectionTokenResponse(val secret: String)
