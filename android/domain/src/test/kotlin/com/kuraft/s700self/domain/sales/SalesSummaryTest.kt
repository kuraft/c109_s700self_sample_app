package com.kuraft.s700self.domain.sales

import com.kuraft.s700self.domain.cart.Cart
import com.kuraft.s700self.domain.money.TaxRate
import com.kuraft.s700self.domain.money.Yen
import com.kuraft.s700self.domain.product.Product
import com.kuraft.s700self.domain.product.ProductId
import com.kuraft.s700self.domain.transaction.Payment
import com.kuraft.s700self.domain.transaction.Transaction
import com.kuraft.s700self.domain.transaction.TransactionId
import com.kuraft.s700self.domain.transaction.TransactionKind
import com.kuraft.s700self.domain.transaction.TransactionStatus
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class SalesSummaryTest {
    private val coffee = Product(ProductId("c"), "コーヒー", Yen(300), TaxRate.REDUCED, null, 0)
    private val cart = Cart().add(coffee)

    private fun sale(id: String, payment: Payment, status: TransactionStatus = TransactionStatus.COMPLETED) =
        Transaction.sale(TransactionId(id), Instant.EPOCH, cart, payment).copy(status = status)

    @Test
    fun splitsByPaymentTypeAndBrand() {
        val summary = SalesSummary.of(
            listOf(
                sale("1", Payment.Card("pi1", "s", "visa", "1")),
                sale("2", Payment.Card("pi2", "s", "VISA", "2")),
                sale("3", Payment.Card("pi3", "s", "jcb", "3")),
                sale("4", Payment.Cash(Yen(500), Yen(200))),
                sale("5", Payment.Cash(Yen(300), Yen(0)), TransactionStatus.REFUNDED),
                sale("6", Payment.Cash(Yen(300), Yen(0)), TransactionStatus.INCOMPLETE),
                Transaction.cashMovement(TransactionId("d"), Instant.EPOCH, TransactionKind.DEPOSIT, Yen(10000)),
            ),
        )
        assertEquals(Tally(4, Yen(1200)), summary.total)
        assertEquals(Tally(3, Yen(900)), summary.card)
        assertEquals(Tally(1, Yen(300)), summary.cash)
        assertEquals(mapOf("jcb" to Tally(1, Yen(300)), "visa" to Tally(2, Yen(600))), summary.cardByBrand)
        assertEquals(mapOf(TaxRate.REDUCED to Yen(88)), summary.taxes)
        assertEquals(Tally(1, Yen(300)), summary.refunded)
        assertEquals(Tally(1, Yen(10000)), summary.deposits)
        assertEquals(Tally(1, Yen(300)), summary.incomplete)
    }
}
