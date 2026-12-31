package com.kuraft.s700self.domain.connection

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

data class ServerAddress(val host: String, val port: Int, val name: String? = null)

data class FoundServer(val name: String, val host: String, val port: Int)

interface ServerFinder {
    fun find(): Flow<List<FoundServer>>
}

interface ServerAddressRepository {
    fun observe(): StateFlow<ServerAddress?>
    suspend fun save(address: ServerAddress)
    suspend fun replace(expected: ServerAddress, address: ServerAddress): Boolean
}

class ChooseServer(private val repository: ServerAddressRepository) {
    suspend fun select(found: FoundServer) =
        repository.save(ServerAddress(found.host, found.port, found.name))

    suspend fun enter(host: String, port: Int): Boolean {
        val h = host.trim()
        if (!HOST.matches(h) || port !in 1..65535) return false
        repository.save(ServerAddress(h, port))
        return true
    }

    private companion object {
        val HOST = Regex("^[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?(\\.[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?)*$")
    }
}

class FollowServer(private val finder: ServerFinder, private val repository: ServerAddressRepository) {
    suspend operator fun invoke() {
        finder.find().collect { found ->
            val current = repository.observe().value ?: return@collect
            val name = current.name ?: return@collect
            val moved = found.firstOrNull { it.name == name } ?: return@collect
            if (moved.host != current.host || moved.port != current.port) {
                repository.replace(current, current.copy(host = moved.host, port = moved.port))
            }
        }
    }
}
