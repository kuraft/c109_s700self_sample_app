package com.kuraft.s700self.data.local

import android.content.Context
import androidx.core.content.edit
import com.kuraft.s700self.domain.connection.ServerAddress
import com.kuraft.s700self.domain.connection.ServerAddressRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class PrefsServerAddressRepository(context: Context, private val default: ServerAddress?) : ServerAddressRepository {
    private val prefs = context.getSharedPreferences("server", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(read())

    override fun observe(): StateFlow<ServerAddress?> = state

    private val lock = Mutex()

    override suspend fun save(address: ServerAddress) = lock.withLock { write(address) }

    override suspend fun replace(expected: ServerAddress, address: ServerAddress): Boolean = lock.withLock {
        if (state.value != expected) return@withLock false
        write(address)
        true
    }

    private suspend fun write(address: ServerAddress) = withContext(Dispatchers.IO + NonCancellable) {
        prefs.edit(commit = true) {
            putString(KEY_HOST, address.host)
            putInt(KEY_PORT, address.port)
            putString(KEY_NAME, address.name)
        }
        state.value = address
    }

    private fun read(): ServerAddress? {
        val host = prefs.getString(KEY_HOST, null) ?: return default
        return ServerAddress(host, prefs.getInt(KEY_PORT, 0), prefs.getString(KEY_NAME, null))
    }

    private companion object {
        const val KEY_HOST = "host"
        const val KEY_PORT = "port"
        const val KEY_NAME = "name"
    }
}
