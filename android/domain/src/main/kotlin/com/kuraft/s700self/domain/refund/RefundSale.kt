package com.kuraft.s700self.domain.refund

import com.kuraft.s700self.domain.cashbox.CashBox
import com.kuraft.s700self.domain.cashbox.CashMachineRefusedException
import com.kuraft.s700self.domain.money.Yen
import com.kuraft.s700self.domain.transaction.Payment
import com.kuraft.s700self.domain.transaction.Transaction
import com.kuraft.s700self.domain.transaction.TransactionKind
import com.kuraft.s700self.domain.transaction.TransactionRepository
import com.kuraft.s700self.domain.transaction.TransactionStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

interface CardRefunds {
    suspend fun refund(paymentIntentId: String, clientSecret: String, amount: Yen): CardRefundResult

    /** The amount Stripe has refunded on the payment so far, or null when it cannot be told. */
    suspend fun refundedAmount(paymentIntentId: String, clientSecret: String): Yen?
}

sealed interface CardRefundResult {
    data class Refunded(val refundId: String) : CardRefundResult
    data class Failed(val reason: String) : CardRefundResult
    data class Unknown(val reason: String) : CardRefundResult

    /** Card refunds from this device are not enabled on the Stripe account; nothing was refunded. */
    data object Unavailable : CardRefundResult
}

sealed interface RefundOutcome {
    data class Refunded(val transaction: Transaction) : RefundOutcome
    data class ShortChange(val transaction: Transaction, val dispensed: Yen) : RefundOutcome
    data class Failed(val reason: String) : RefundOutcome

    /** Stripe may or may not have refunded; the sale stays refundable since Stripe refuses a second full refund. */
    data class Unknown(val transaction: Transaction) : RefundOutcome

    data object CardUnavailable : RefundOutcome
}

class RefundSale(
    private val cards: CardRefunds,
    private val cashBox: CashBox,
    private val transactions: TransactionRepository,
) {
    fun canRefund(t: Transaction) = t.kind == TransactionKind.SALE && t.status == TransactionStatus.COMPLETED

    suspend operator fun invoke(shown: Transaction): RefundOutcome {
        val t = runCatching { transactions.get(shown.id) }.getOrNull() ?: shown
        if (!canRefund(t)) return RefundOutcome.Failed("not refundable")
        return try {
            when (val p = t.payment) {
                is Payment.Card -> refundCard(t, p)
                is Payment.Cash -> refundCash(t)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            RefundOutcome.Failed(e.message ?: e.javaClass.simpleName)
        }
    }

    private suspend fun refundCard(t: Transaction, p: Payment.Card): RefundOutcome {
        val result = when (val r = attempt { cards.refund(p.paymentIntentId, p.clientSecret, t.total) }) {
            is CardRefundResult.Refunded -> r
            is CardRefundResult.Failed -> if (refunded(t, p) == true) CardRefundResult.Refunded("") else r
            is CardRefundResult.Unknown -> resolveRefund(t, p, r)
            CardRefundResult.Unavailable -> r
        }
        return when (result) {
            is CardRefundResult.Refunded ->
                RefundOutcome.Refunded(markRefunded(t, if (result.refundId.isEmpty()) "refund card" else "refund ${result.refundId}"))
            is CardRefundResult.Failed -> RefundOutcome.Failed(result.reason)
            CardRefundResult.Unavailable -> RefundOutcome.CardUnavailable
            is CardRefundResult.Unknown -> {
                val noted = t.withNote("refund result unknown: ${result.reason}")
                runCatching { transactions.save(noted) }
                RefundOutcome.Unknown(noted)
            }
        }
    }

    private suspend fun resolveRefund(t: Transaction, p: Payment.Card, unknown: CardRefundResult.Unknown): CardRefundResult {
        repeat(RESOLVE_ATTEMPTS) {
            delay(RESOLVE_INTERVAL_MILLIS)
            when (refunded(t, p)) {
                true -> return CardRefundResult.Refunded("")
                false -> return CardRefundResult.Failed(unknown.reason)
                null -> {}
            }
        }
        return unknown
    }

    private suspend fun refunded(t: Transaction, p: Payment.Card): Boolean? = try {
        cards.refundedAmount(p.paymentIntentId, p.clientSecret)?.let { it >= t.total }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private suspend inline fun attempt(block: () -> CardRefundResult): CardRefundResult = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        CardRefundResult.Unknown(e.message ?: e.javaClass.simpleName)
    }

    // The key changes only after a refusal: an unanswered request is resent under the same key so it pays out once.
    private suspend fun refundCash(t: Transaction): RefundOutcome {
        val d = try {
            cashBox.withdraw(t.total, "refund:${t.id.value}:${t.refundAttempts}")
        } catch (e: CancellationException) {
            throw e
        } catch (e: CashMachineRefusedException) {
            return refused(t, e.message ?: "refused")
        } catch (e: Exception) {
            runCatching { transactions.save(t.withNote("refund result unknown: ${e.message}")) }
            throw e
        }
        if (d.ok && d.amount == t.total) return RefundOutcome.Refunded(markRefunded(t, "refund cash"))
        if (d.amount == Yen(0)) return refused(t, "nothing dispensed")
        val noted = t.withNote("refund dispensed ${d.amount.amount} of ${t.total.amount}").copy(status = TransactionStatus.INCOMPLETE)
        runCatching { transactions.save(noted) }
        return RefundOutcome.ShortChange(noted, d.amount)
    }

    private suspend fun refused(t: Transaction, reason: String): RefundOutcome {
        runCatching { transactions.save(t.withNote("refund refused: $reason").copy(refundAttempts = t.refundAttempts + 1)) }
        return RefundOutcome.Failed(reason)
    }

    private suspend fun markRefunded(t: Transaction, note: String): Transaction {
        val refunded = t.withNote(note).copy(status = TransactionStatus.REFUNDED)
        runCatching { transactions.save(refunded) }
        return refunded
    }

    private fun Transaction.withNote(note: String) = copy(note = listOfNotNull(this.note, note).joinToString("; "))

    private companion object {
        const val RESOLVE_ATTEMPTS = 5
        const val RESOLVE_INTERVAL_MILLIS = 2_000L
    }
}
