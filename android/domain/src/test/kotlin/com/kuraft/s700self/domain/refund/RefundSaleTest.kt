package com.kuraft.s700self.domain.refund

import com.kuraft.s700self.domain.cart.Cart
import com.kuraft.s700self.domain.cashbox.CashBox
import com.kuraft.s700self.domain.cashbox.CashBoxStatus
import com.kuraft.s700self.domain.cashbox.CashInventory
import com.kuraft.s700self.domain.cashbox.CashMachineRefusedException
import com.kuraft.s700self.domain.cashbox.CollectTarget
import com.kuraft.s700self.domain.cashbox.Dispensed
import com.kuraft.s700self.domain.money.TaxRate
import com.kuraft.s700self.domain.cashbox.ResetResult
import com.kuraft.s700self.domain.money.Yen
import com.kuraft.s700self.domain.product.Product
import com.kuraft.s700self.domain.product.ProductId
import com.kuraft.s700self.domain.testing.FakeTransactions
import com.kuraft.s700self.domain.transaction.Payment
import com.kuraft.s700self.domain.transaction.Transaction
import com.kuraft.s700self.domain.transaction.TransactionId
import com.kuraft.s700self.domain.transaction.TransactionStatus
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class RefundSaleTest {
    private class Cards : CardRefunds {
        var result: CardRefundResult = CardRefundResult.Refunded("re_1")
        val refundedAmounts = ArrayDeque<Yen?>()
        var lookups = 0
        override suspend fun refund(paymentIntentId: String, clientSecret: String, amount: Yen) = result
        override suspend fun refundedAmount(paymentIntentId: String, clientSecret: String): Yen? {
            lookups++
            return refundedAmounts.removeFirstOrNull()
        }
    }

    private class Box : CashBox {
        var dispensed: Dispensed? = null
        val keys = mutableListOf<String>()
        override suspend fun status() = CashBoxStatus(CashInventory(emptyMap(), Yen(0)), false)
        override suspend fun takeControl() = Unit
        override suspend fun beginSupply() = Unit
        override suspend fun supplyCounts() = CashInventory(emptyMap(), Yen(0))
        override suspend fun endSupply() = CashInventory(emptyMap(), Yen(0))
        override suspend fun collect(target: CollectTarget, idempotencyKey: String) = Dispensed(Yen(0), true)
        override suspend fun commitDeposit(idempotencyKey: String) = Yen(0)
        var refuse = false
        var fail = false
        override suspend fun withdraw(amount: Yen, idempotencyKey: String): Dispensed {
            keys += idempotencyKey
            if (refuse) throw CashMachineRefusedException("busy")
            if (fail) throw java.io.IOException("timeout")
            return dispensed ?: Dispensed(amount, true)
        }
        override suspend fun reset(idempotencyKey: String): ResetResult = error("unused")
    }

    private val cart = Cart().add(Product(ProductId("p"), "コーヒー", Yen(300), TaxRate.REDUCED, null, 0))
    private val cards = Cards()
    private val box = Box()
    private val transactions = FakeTransactions()
    private val refund = RefundSale(cards, box, transactions)

    private fun sale(payment: Payment) = Transaction.sale(TransactionId("t1"), Instant.EPOCH, cart, payment)

    @Test
    fun cardRefundMarksRefunded() = runTest {
        val outcome = refund(sale(Payment.Card("pi", "secret", "visa", "4242")))
        val t = (outcome as RefundOutcome.Refunded).transaction
        assertEquals(TransactionStatus.REFUNDED, t.status)
        assertEquals(t, transactions.saved.value.single())
    }

    @Test
    fun failedCardRefundKeepsSale() = runTest {
        cards.result = CardRefundResult.Failed("declined")
        assertTrue(refund(sale(Payment.Card("pi", "secret", null, null))) is RefundOutcome.Failed)
        assertTrue(transactions.saved.value.isEmpty())
    }

    @Test
    fun unavailableCardRefundLeavesSaleUntouched() = runTest {
        cards.result = CardRefundResult.Unavailable
        assertEquals(RefundOutcome.CardUnavailable, refund(sale(Payment.Card("pi", "secret", null, null))))
        assertEquals(0, cards.lookups)
        assertTrue(transactions.saved.value.isEmpty())
    }

    @Test
    fun unknownCardRefundThatWentThroughIsMarkedRefunded() = runTest {
        cards.result = CardRefundResult.Unknown("network")
        cards.refundedAmounts += null
        cards.refundedAmounts += Yen(300)
        val outcome = refund(sale(Payment.Card("pi", "secret", null, null)))
        assertEquals(TransactionStatus.REFUNDED, (outcome as RefundOutcome.Refunded).transaction.status)
    }

    @Test
    fun unknownCardRefundThatDidNotHappenFails() = runTest {
        cards.result = CardRefundResult.Unknown("network")
        cards.refundedAmounts += Yen(0)
        assertTrue(refund(sale(Payment.Card("pi", "secret", null, null))) is RefundOutcome.Failed)
        assertTrue(transactions.saved.value.isEmpty())
    }

    @Test
    fun unresolvedCardRefundIsNotedAndStaysRefundable() = runTest {
        cards.result = CardRefundResult.Unknown("network")
        val t = (refund(sale(Payment.Card("pi", "secret", null, null))) as RefundOutcome.Unknown).transaction
        assertEquals(5, cards.lookups)
        assertEquals(TransactionStatus.COMPLETED, t.status)
        assertTrue(refund.canRefund(t))
        assertEquals(t, transactions.saved.value.single())
    }

    @Test
    fun refusedRetryOfFinishedCardRefundIsMarkedRefunded() = runTest {
        cards.result = CardRefundResult.Failed("charge_already_refunded")
        cards.refundedAmounts += Yen(300)
        assertTrue(refund(sale(Payment.Card("pi", "secret", null, null))) is RefundOutcome.Refunded)
    }

    @Test
    fun cashRefundUsesStableKey() = runTest {
        refund(sale(Payment.Cash(Yen(500), Yen(200))))
        assertEquals(listOf("refund:t1:0"), box.keys)
        assertEquals(TransactionStatus.REFUNDED, transactions.saved.value.single().status)
    }

    @Test
    fun refusedCashRefundIsRetriedUnderNewKey() = runTest {
        val t = sale(Payment.Cash(Yen(300), Yen(0)))
        box.refuse = true
        assertTrue(refund(t) is RefundOutcome.Failed)
        box.refuse = false
        assertTrue(refund(t) is RefundOutcome.Refunded)
        assertEquals(listOf("refund:t1:0", "refund:t1:1"), box.keys)
    }

    @Test
    fun cashRefundThatPaidNothingStaysRefundable() = runTest {
        val t = sale(Payment.Cash(Yen(300), Yen(0)))
        box.dispensed = Dispensed(Yen(0), false)
        assertTrue(refund(t) is RefundOutcome.Failed)
        val saved = transactions.saved.value.single()
        assertEquals(TransactionStatus.COMPLETED, saved.status)
        assertEquals(1, saved.refundAttempts)
    }

    @Test
    fun unansweredCashRefundIsResentUnderSameKey() = runTest {
        val t = sale(Payment.Cash(Yen(300), Yen(0)))
        box.fail = true
        assertTrue(refund(t) is RefundOutcome.Failed)
        box.fail = false
        assertTrue(refund(t) is RefundOutcome.Refunded)
        assertEquals(listOf("refund:t1:0", "refund:t1:0"), box.keys)
    }

    @Test
    fun shortCashRefundIsNoted() = runTest {
        box.dispensed = Dispensed(Yen(100), false)
        val outcome = refund(sale(Payment.Cash(Yen(300), Yen(0))))
        assertTrue(outcome is RefundOutcome.ShortChange)
        assertEquals(TransactionStatus.INCOMPLETE, transactions.saved.value.single().status)
    }

    @Test
    fun refundedSaleCannotBeRefundedAgain() = runTest {
        val t = sale(Payment.Cash(Yen(300), Yen(0))).copy(status = TransactionStatus.REFUNDED)
        assertTrue(refund(t) is RefundOutcome.Failed)
    }
}
