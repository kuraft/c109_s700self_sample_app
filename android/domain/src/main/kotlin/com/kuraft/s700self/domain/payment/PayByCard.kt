package com.kuraft.s700self.domain.payment

import com.kuraft.s700self.domain.cart.Cart
import com.kuraft.s700self.domain.transaction.Payment
import com.kuraft.s700self.domain.transaction.Transaction
import com.kuraft.s700self.domain.transaction.TransactionIdGenerator
import com.kuraft.s700self.domain.transaction.TransactionRepository
import com.kuraft.s700self.domain.transaction.TransactionStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock

sealed interface CardCheckoutResult {
    data class Paid(val transaction: Transaction, val recorded: Boolean = true) : CardCheckoutResult
    data class Failed(val reason: String) : CardCheckoutResult
    data object Canceled : CardCheckoutResult

    /** Stripe may or may not have charged the card; [transaction] is kept as incomplete. */
    data class Unknown(val transaction: Transaction) : CardCheckoutResult
}

class PayByCard(
    private val cards: CardPayments,
    private val transactions: TransactionRepository,
    private val ids: TransactionIdGenerator,
    private val clock: Clock,
) {
    private val mutex = Mutex()
    private var pending: CardIntent? = null

    suspend fun prepare(cart: Cart) = mutex.withLock {
        if (cart.isEmpty) return@withLock
        try {
            intentFor(cart)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    suspend operator fun invoke(cart: Cart): CardCheckoutResult = mutex.withLock {
        require(!cart.isEmpty) { "cart is empty" }
        val intent = try {
            intentFor(cart)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return CardCheckoutResult.Failed(e.message ?: e.javaClass.simpleName)
        }
        val result = when (val processed = attempt { cards.process(intent) }) {
            is CardResult.Unknown -> resolve(intent, processed)
            else -> processed
        }
        when (result) {
            is CardResult.Failed -> CardCheckoutResult.Failed(result.reason)
            CardResult.Canceled -> CardCheckoutResult.Canceled
            is CardResult.Approved -> {
                pending = null
                val payment = Payment.Card(intent.paymentIntentId, intent.clientSecret, result.card.brand, result.card.last4, result.card.slip)
                val transaction = Transaction.sale(ids.next(), clock.instant(), cart, payment)
                CardCheckoutResult.Paid(transaction, recorded = saveWithRetry(transaction))
            }
            is CardResult.Unknown -> {
                pending = null
                val payment = Payment.Card(intent.paymentIntentId, intent.clientSecret, null, null)
                val transaction = Transaction.sale(ids.next(), clock.instant(), cart, payment)
                    .copy(status = TransactionStatus.INCOMPLETE, note = "card result unknown: ${result.reason}")
                saveWithRetry(transaction)
                CardCheckoutResult.Unknown(transaction)
            }
        }
    }

    private suspend fun resolve(intent: CardIntent, unknown: CardResult.Unknown): CardResult {
        repeat(RESOLVE_ATTEMPTS) {
            delay(RESOLVE_INTERVAL_MILLIS)
            when (val r = attempt { cards.retrieve(intent) }) {
                is CardResult.Approved, is CardResult.Failed -> return r
                else -> {}
            }
        }
        return unknown
    }

    private suspend inline fun attempt(block: () -> CardResult): CardResult = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        CardResult.Unknown(e.message ?: e.javaClass.simpleName)
    }

    suspend fun abandon() = mutex.withLock {
        val intent = pending ?: return@withLock
        pending = null
        runCatching { cards.cancel(intent) }
    }

    private suspend fun saveWithRetry(transaction: Transaction): Boolean {
        repeat(SAVE_ATTEMPTS) {
            try {
                transactions.save(transaction)
                return true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
        return false
    }

    private suspend fun intentFor(cart: Cart): CardIntent =
        reusableIntent(cart) ?: cards.create(cart.total).also { pending = it }

    private suspend fun reusableIntent(cart: Cart): CardIntent? {
        val current = pending ?: return null
        if (current.amount == cart.total) return current
        pending = null
        runCatching { cards.cancel(current) }
        return null
    }

    private companion object {
        const val SAVE_ATTEMPTS = 3
        const val RESOLVE_ATTEMPTS = 5
        const val RESOLVE_INTERVAL_MILLIS = 2_000L
    }
}
