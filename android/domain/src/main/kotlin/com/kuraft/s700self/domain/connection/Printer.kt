package com.kuraft.s700self.domain.connection

data class FoundPrinter(val address: String, val name: String)

enum class PaperWidth(val mm: Int) {
    MM58(58),
    MM80(80),
    ;

    companion object {
        fun of(mm: Int): PaperWidth? = entries.firstOrNull { it.mm == mm }
    }
}

data class PrinterSettings(val address: String?, val paperWidth: PaperWidth?)

interface PrinterSetup {
    suspend fun find(): List<FoundPrinter>
    suspend fun settings(): PrinterSettings
    suspend fun select(address: String)
    suspend fun selectPaperWidth(width: PaperWidth)
}
