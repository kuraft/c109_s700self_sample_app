package com.kuraft.s700self.data.local

import com.kuraft.s700self.domain.cart.Cart
import com.kuraft.s700self.domain.money.TaxRate
import com.kuraft.s700self.domain.money.Yen
import com.kuraft.s700self.domain.product.Product
import com.kuraft.s700self.domain.product.ProductId
import com.kuraft.s700self.domain.transaction.CardSlip
import com.kuraft.s700self.domain.transaction.Payment
import com.kuraft.s700self.domain.transaction.Transaction
import com.kuraft.s700self.domain.transaction.TransactionId
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class TransactionEntityTest {
    private val cart = Cart()
        .add(Product(ProductId("a"), "コーヒー", Yen(330), TaxRate.STANDARD, null, 0))
        .add(Product(ProductId("b"), "パン", Yen(216), TaxRate.REDUCED, null, 1))
    private val at = Instant.parse("2026-12-11T03:00:00Z")

    @Test
    fun cardSaleRoundTrips() {
        val t = Transaction.sale(TransactionId("t1"), at, cart, Payment.Card("pi_1", "pi_1_secret", "visa", "4242"))
        assertEquals(t, TransactionEntity.from(t).toDomain())
    }

    @Test
    fun cardSlipRoundTrips() {
        val slip = CardSlip("credit", "JCB Credit", "A0000000651010", "127460", "00")
        val t = Transaction.sale(TransactionId("t3"), at, cart, Payment.Card("pi_3", "pi_3_secret", "jcb", "4814", slip))
        assertEquals(t, TransactionEntity.from(t).toDomain())
    }

    @Test
    fun cashSaleRoundTrips() {
        val t = Transaction.sale(TransactionId("t2"), at, cart, Payment.Cash(Yen(1000), Yen(454)))
            .copy(note = "dispense aborted")
        assertEquals(t, TransactionEntity.from(t).toDomain())
    }
}
