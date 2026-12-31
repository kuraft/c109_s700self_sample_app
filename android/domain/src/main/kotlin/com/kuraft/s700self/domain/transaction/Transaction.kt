package com.kuraft.s700self.domain.transaction

import com.kuraft.s700self.domain.cart.Cart
import com.kuraft.s700self.domain.cart.TaxSummary
import com.kuraft.s700self.domain.money.TaxRate
import com.kuraft.s700self.domain.money.Yen
import com.kuraft.s700self.domain.product.ProductId
import java.time.Instant

@JvmInline
value class TransactionId(val value: String)

enum class TransactionKind { SALE, DEPOSIT, WITHDRAWAL }

enum class TransactionStatus { COMPLETED, INCOMPLETE, REFUNDED }

data class TransactionLine(
    val productId: ProductId,
    val name: String,
    val unitPrice: Yen,
    val taxRate: TaxRate,
    val quantity: Int,
) {
    val subtotal: Yen get() = unitPrice * quantity
}

sealed interface Payment {
    data class Card(
        val paymentIntentId: String,
        val clientSecret: String,
        val brand: String?,
        val last4: String?,
        val slip: CardSlip? = null,
    ) : Payment

    data class Cash(val received: Yen, val change: Yen) : Payment
}

/** What the reader returns for the card slip; card networks require the account type, application name and AID. */
data class CardSlip(
    val accountType: String?,
    val applicationName: String?,
    val aid: String?,
    val authorizationCode: String?,
    val authorizationResponseCode: String?,
)

data class Transaction(
    val id: TransactionId,
    val createdAt: Instant,
    val kind: TransactionKind,
    val lines: List<TransactionLine>,
    val total: Yen,
    val taxes: List<TaxSummary>,
    val payment: Payment,
    val status: TransactionStatus,
    val note: String? = null,
    /** Cash refunds the machine refused so far; the next one needs a new idempotency key. */
    val refundAttempts: Int = 0,
) {
    companion object {
        fun sale(id: TransactionId, at: Instant, cart: Cart, payment: Payment) = Transaction(
            id = id,
            createdAt = at,
            kind = TransactionKind.SALE,
            lines = cart.lines.map {
                TransactionLine(it.product.id, it.product.name, it.product.price, it.product.taxRate, it.quantity)
            },
            total = cart.total,
            taxes = cart.taxSummaries,
            payment = payment,
            status = TransactionStatus.COMPLETED,
        )

        fun cashMovement(id: TransactionId, at: Instant, kind: TransactionKind, amount: Yen): Transaction {
            require(kind != TransactionKind.SALE) { "not a cash movement: $kind" }
            return Transaction(
                id = id,
                createdAt = at,
                kind = kind,
                lines = emptyList(),
                total = amount,
                taxes = emptyList(),
                payment = Payment.Cash(received = amount, change = Yen(0)),
                status = TransactionStatus.COMPLETED,
            )
        }
    }
}
