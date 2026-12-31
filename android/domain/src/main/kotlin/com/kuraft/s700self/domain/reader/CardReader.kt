package com.kuraft.s700self.domain.reader

import kotlinx.coroutines.flow.StateFlow

interface CardReader {
    val state: StateFlow<ReaderState>
    suspend fun connect()
}

sealed interface ReaderState {
    data object Disconnected : ReaderState
    data object Connecting : ReaderState
    data object Connected : ReaderState
    data class Failed(val reason: String) : ReaderState
}
