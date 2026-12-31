package com.kuraft.s700self.domain.receipt

import com.kuraft.s700self.domain.cart.Cart
import com.kuraft.s700self.domain.money.TaxRate
import com.kuraft.s700self.domain.money.Yen
import com.kuraft.s700self.domain.product.Product
import com.kuraft.s700self.domain.product.ProductId
import com.kuraft.s700self.domain.settings.StoreSettings
import com.kuraft.s700self.domain.testing.FakeSettings
import com.kuraft.s700self.domain.transaction.CardSlip
import com.kuraft.s700self.domain.transaction.Payment
import com.kuraft.s700self.domain.transaction.Transaction
import com.kuraft.s700self.domain.transaction.TransactionId
import com.kuraft.s700self.domain.transaction.TransactionKind
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class PrintReceiptTest {
    private val printed = mutableListOf<Receipt>()
    private val print = PrintReceipt(
        { printed += it },
        FakeSettings(StoreSettings("店", null, "T1234567890123")),
        ZoneId.of("Asia/Tokyo"),
    )
    private val cart = Cart().add(Product(ProductId("p"), "コーヒー", Yen(300), TaxRate.REDUCED, null, 0))

    @Test
    fun saleReceiptUsesLocalTimeAndSettings() = runTest {
        val t = Transaction.sale(TransactionId("t1"), Instant.parse("2026-12-11T05:03:00Z"), cart, Payment.Cash(Yen(500), Yen(200)))
        print(t)
        val r = printed.single()
        assertEquals("2026/12/11 14:03", r.time)
        assertEquals("T1234567890123", r.registrationNumber)
        assertEquals(listOf(ReceiptTax(8, 300, 22)), r.taxes)
        assertEquals(ReceiptPayment.Cash(500, 200), r.payment)
    }

    @Test
    fun cardReceiptCarriesUnitPriceAndSlip() = runTest {
        val slip = CardSlip("credit", "JCB Credit", "A0000000651010", "127460", "00")
        val t = Transaction.sale(TransactionId("t2"), Instant.EPOCH, cart.add(cart.lines.single().product), Payment.Card("pi", "s", "jcb", "4814", slip))
        print(t)
        val r = printed.single()
        assertEquals(listOf(ReceiptLine("コーヒー", 300, 2, 600, 8)), r.lines)
        assertEquals(ReceiptPayment.Card("jcb", "4814", slip), r.payment)
    }

    @Test
    fun cashMovementIsNotPrinted() = runTest {
        val t = Transaction.cashMovement(TransactionId("d"), Instant.EPOCH, TransactionKind.DEPOSIT, Yen(1000))
        assertFalse(print(t))
        assertEquals(0, printed.size)
    }

    @Test
    fun printerFailureReturnsFalse() = runTest {
        val failing = PrintReceipt({ error("offline") }, FakeSettings(), ZoneId.of("Asia/Tokyo"))
        assertFalse(failing(Transaction.sale(TransactionId("t"), Instant.EPOCH, cart, Payment.Cash(Yen(300), Yen(0)))))
    }
}
