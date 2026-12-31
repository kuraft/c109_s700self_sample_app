package com.kuraft.s700self.data.server

import com.kuraft.s700self.domain.connection.FoundPrinter
import com.kuraft.s700self.domain.connection.PaperWidth
import com.kuraft.s700self.domain.connection.PrinterSettings
import com.kuraft.s700self.domain.connection.PrinterSetup
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.io.IOException

class ServerPrinterSetup(private val client: ServerClient) : PrinterSetup {
    override suspend fun find(): List<FoundPrinter> {
        val res = client.call("GET", "v1/printers", slow = true)
        if (res.code !in 200..299) throw IOException("find printers: HTTP ${res.code}")
        return client.json.decodeFromString<PrintersBody>(res.body).printers.map { FoundPrinter(it.addr, it.name) }
    }

    override suspend fun settings(): PrinterSettings {
        val res = client.call("GET", "v1/printer")
        if (res.code !in 200..299) throw IOException("printer: HTTP ${res.code}")
        return client.json.decodeFromString<SelectionBody>(res.body)
            .let { PrinterSettings(it.addr ?: it.device, it.paperWidthMm?.let(PaperWidth::of)) }
    }

    override suspend fun select(address: String) = update(ChangeBody(addr = address))

    override suspend fun selectPaperWidth(width: PaperWidth) = update(ChangeBody(paperWidthMm = width.mm))

    private suspend fun update(change: ChangeBody) {
        val res = client.call("PUT", "v1/printer", client.jsonBody(client.json.encodeToString(change)))
        if (res.code !in 200..299) throw IOException("update printer: HTTP ${res.code}")
    }
}

@Serializable
private data class PrintersBody(val printers: List<PrinterBody>)

@Serializable
private data class PrinterBody(val addr: String, val name: String = "")

@Serializable
private data class SelectionBody(
    val addr: String? = null,
    val device: String? = null,
    @SerialName("paper_width_mm") val paperWidthMm: Int? = null,
)

@Serializable
private data class ChangeBody(
    val addr: String? = null,
    @SerialName("paper_width_mm") val paperWidthMm: Int? = null,
)
