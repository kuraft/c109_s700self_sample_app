package com.kuraft.s700self.domain.reader

class ConnectCardReader(private val reader: CardReader) {
    suspend operator fun invoke() {
        if (reader.state.value is ReaderState.Connected || reader.state.value is ReaderState.Connecting) return
        reader.connect()
    }
}
