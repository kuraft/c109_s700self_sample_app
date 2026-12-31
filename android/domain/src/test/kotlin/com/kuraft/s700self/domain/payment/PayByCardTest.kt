package com.kuraft.s700self.domain.payment

import com.kuraft.s700self.domain.cart.Cart
import com.kuraft.s700self.domain.money.TaxRate
import com.kuraft.s700self.domain.money.Yen
import com.kuraft.s700self.domain.product.Product
import com.kuraft.s700self.domain.product.ProductId
import com.kuraft.s700self.domain.testing.FakeTransactions
import com.kuraft.s700self.domain.transaction.Payment
import com.kuraft.s700self.domain.transaction.TransactionId
import com.kuraft.s700self.domain.transaction.TransactionStatus
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class PayByCardTest {
    private class FakeCards : CardPayments {
        val created = mutableListOf<CardIntent>()
        val canceled = mutableListOf<CardIntent>()
        val results = ArrayDeque<CardResult>()
        var failCreate = false

        override suspend fun create(amount: Yen) =
            if (failCreate) throw IllegalStateException("offline") else CardIntent("pi_${created.size}", "secret_${created.size}", amount).also { created += it }

        val retrieved = ArrayDeque<CardResult>()
        var retrieves = 0

        override suspend fun process(intent: CardIntent) = results.removeFirst()
        override suspend fun retrieve(intent: CardIntent): CardResult {
            retrieves++
            return retrieved.removeFirstOrNull() ?: throw IllegalStateException("offline")
        }
        override suspend fun cancel(intent: CardIntent) {
            canceled += intent
        }
    }

    private val coffee = Product(ProductId("c"), "coffee", Yen(330), TaxRate.STANDARD, null, 0)
    private val cards = FakeCards()
    private val transactions = FakeTransactions()
    private val clock = Clock.fixed(Instant.parse("2026-12-11T03:00:00Z"), ZoneOffset.UTC)
    private var nextId = 0
    private val payByCard = PayByCard(cards, transactions, { TransactionId("t${nextId++}") }, clock)

    private val approved = CardResult.Approved(CardDetails("visa", "4242"))

    @Test
    fun approvedPaymentIsRecorded() = runTest {
        cards.results += approved
        val result = payByCard(Cart().add(coffee))

        val paid = result as CardCheckoutResult.Paid
        assertEquals(Payment.Card("pi_0", "secret_0", "visa", "4242"), paid.transaction.payment)
        assertEquals(Yen(330), paid.transaction.total)
        assertEquals(listOf(paid.transaction), transactions.saved.value)
    }

    @Test
    fun preparedIntentIsUsedForPayment() = runTest {
        cards.results += approved
        val cart = Cart().add(coffee)

        payByCard.prepare(cart)
        assertEquals(1, cards.created.size)
        assertTrue(payByCard(cart) is CardCheckoutResult.Paid)
        assertEquals(1, cards.created.size)
    }

    @Test
    fun failedPrepareIsRetriedOnPayment() = runTest {
        cards.failCreate = true
        payByCard.prepare(Cart().add(coffee))
        cards.failCreate = false
        cards.results += approved

        assertTrue(payByCard(Cart().add(coffee)) is CardCheckoutResult.Paid)
        assertEquals(1, cards.created.size)
    }

    @Test
    fun declinedPaymentReusesIntentOnRetry() = runTest {
        cards.results += CardResult.Failed("declined")
        cards.results += approved
        val cart = Cart().add(coffee)

        assertTrue(payByCard(cart) is CardCheckoutResult.Failed)
        assertTrue(payByCard(cart) is CardCheckoutResult.Paid)
        assertEquals(1, cards.created.size)
        assertTrue(cards.canceled.isEmpty())
    }

    @Test
    fun changedAmountCancelsOldIntent() = runTest {
        cards.results += CardResult.Failed("declined")
        cards.results += approved

        payByCard(Cart().add(coffee))
        payByCard(Cart().add(coffee).add(coffee))

        assertEquals(listOf(Yen(330), Yen(660)), cards.created.map { it.amount })
        assertEquals(listOf(cards.created[0]), cards.canceled)
    }

    @Test
    fun abandonCancelsPendingIntent() = runTest {
        cards.results += CardResult.Failed("declined")
        payByCard(Cart().add(coffee))

        payByCard.abandon()
        payByCard.abandon()

        assertEquals(listOf(cards.created[0]), cards.canceled)
        assertTrue(transactions.saved.value.isEmpty())
    }

    @Test
    fun approvedPaymentIsPaidEvenIfRecordingFails() = runTest {
        cards.results += approved
        val failing = object : com.kuraft.s700self.domain.transaction.TransactionRepository by transactions {
            override suspend fun save(transaction: com.kuraft.s700self.domain.transaction.Transaction) =
                throw IllegalStateException("disk full")
        }
        val result = PayByCard(cards, failing, { TransactionId("x") }, clock)(Cart().add(coffee))

        assertEquals(false, (result as CardCheckoutResult.Paid).recorded)
    }

    @Test
    fun unknownResultThatSucceededIsRecordedAsSale() = runTest {
        cards.results += CardResult.Unknown("network")
        cards.retrieved += CardResult.Unknown("status PROCESSING")
        cards.retrieved += approved
        val paid = payByCard(Cart().add(coffee)) as CardCheckoutResult.Paid

        assertEquals(TransactionStatus.COMPLETED, paid.transaction.status)
        assertEquals(listOf(paid.transaction), transactions.saved.value)
    }

    @Test
    fun unknownResultThatFailedReusesIntent() = runTest {
        cards.results += CardResult.Unknown("network")
        cards.retrieved += CardResult.Failed("status REQUIRES_PAYMENT_METHOD")
        cards.results += approved
        val cart = Cart().add(coffee)

        assertTrue(payByCard(cart) is CardCheckoutResult.Failed)
        assertTrue(payByCard(cart) is CardCheckoutResult.Paid)
        assertEquals(1, cards.created.size)
    }

    @Test
    fun unresolvedResultIsKeptAsIncompleteAndIntentIsNotReused() = runTest {
        cards.results += CardResult.Unknown("network")
        cards.results += approved
        val cart = Cart().add(coffee)

        val unknown = payByCard(cart) as CardCheckoutResult.Unknown
        assertEquals(5, cards.retrieves)
        assertEquals(TransactionStatus.INCOMPLETE, unknown.transaction.status)
        assertEquals(Payment.Card("pi_0", "secret_0", null, null), unknown.transaction.payment)
        assertEquals(listOf(unknown.transaction), transactions.saved.value)
        assertTrue(cards.canceled.isEmpty())

        payByCard(cart)
        assertEquals(2, cards.created.size)
    }

    @Test
    fun canceledReadKeepsIntent() = runTest {
        cards.results += CardResult.Canceled
        cards.results += approved
        val cart = Cart().add(coffee)

        assertEquals(CardCheckoutResult.Canceled, payByCard(cart))
        assertTrue(payByCard(cart) is CardCheckoutResult.Paid)
        assertEquals(1, cards.created.size)
    }
}
