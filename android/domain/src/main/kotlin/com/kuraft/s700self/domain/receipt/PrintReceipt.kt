package com.kuraft.s700self.domain.receipt

import com.kuraft.s700self.domain.settings.SettingsRepository
import com.kuraft.s700self.domain.transaction.CardSlip
import com.kuraft.s700self.domain.transaction.Payment
import com.kuraft.s700self.domain.transaction.Transaction
import com.kuraft.s700self.domain.transaction.TransactionKind
import com.kuraft.s700self.domain.transaction.TransactionStatus
import kotlinx.coroutines.CancellationException
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class Receipt(
    val storeName: String,
    val registrationNumber: String?,
    val time: String,
    val transactionId: String,
    val lines: List<ReceiptLine>,
    val total: Long,
    val taxes: List<ReceiptTax>,
    val payment: ReceiptPayment,
    val reprint: Boolean,
)

data class ReceiptLine(val name: String, val unitPrice: Long, val quantity: Int, val amount: Long, val ratePercent: Int)

data class ReceiptTax(val ratePercent: Int, val taxable: Long, val tax: Long)

sealed interface ReceiptPayment {
    data class Card(val brand: String?, val last4: String?, val slip: CardSlip?) : ReceiptPayment
    data class Cash(val received: Long, val change: Long) : ReceiptPayment
}

fun interface ReceiptPrinter {
    suspend fun print(receipt: Receipt)
}

class PrintReceipt(
    private val printer: ReceiptPrinter,
    private val settings: SettingsRepository,
    private val zone: ZoneId,
) {
    fun canPrint(t: Transaction) = t.kind == TransactionKind.SALE && t.status != TransactionStatus.REFUNDED

    suspend operator fun invoke(t: Transaction, reprint: Boolean = false): Boolean {
        if (!canPrint(t)) return false
        return try {
            printer.print(receiptOf(t, reprint))
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun receiptOf(t: Transaction, reprint: Boolean): Receipt {
        val s = settings.current()
        return Receipt(
            storeName = s.storeName,
            registrationNumber = s.registrationNumber?.takeIf { it.isNotBlank() },
            time = TIME.format(t.createdAt.atZone(zone)),
            transactionId = t.id.value,
            lines = t.lines.map { ReceiptLine(it.name, it.unitPrice.amount, it.quantity, it.subtotal.amount, it.taxRate.percent) },
            total = t.total.amount,
            taxes = t.taxes.map { ReceiptTax(it.rate.percent, it.taxIncludedTotal.amount, it.tax.amount) },
            payment = when (val p = t.payment) {
                is Payment.Card -> ReceiptPayment.Card(p.brand, p.last4, p.slip)
                is Payment.Cash -> ReceiptPayment.Cash(p.received.amount, p.change.amount)
            },
            reprint = reprint,
        )
    }

    private companion object {
        val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm")
    }
}
