package com.kuraft.s700self.domain.payment

import com.kuraft.s700self.domain.cart.Cart
import com.kuraft.s700self.domain.money.Yen
import com.kuraft.s700self.domain.transaction.Payment
import com.kuraft.s700self.domain.transaction.Transaction
import com.kuraft.s700self.domain.transaction.TransactionIdGenerator
import com.kuraft.s700self.domain.transaction.TransactionRepository
import com.kuraft.s700self.domain.transaction.TransactionStatus
import kotlinx.coroutines.CancellationException
import java.time.Clock

sealed interface CashCheckoutResult {
    /** The money is in; the change, if any, is still to be paid with [PayByCash.payChange]. */
    data class Paid(val transaction: Transaction) : CashCheckoutResult
    data class NeedMore(val received: Yen) : CashCheckoutResult
    data class NeedsStaff(val transaction: Transaction?) : CashCheckoutResult
}

sealed interface CashCancelResult {
    data object Returned : CashCancelResult
    data class NeedsStaff(val received: Yen, val returned: Yen) : CashCancelResult
}

class PayByCash(
    private val machine: CashMachine,
    private val transactions: TransactionRepository,
    private val ids: TransactionIdGenerator,
    private val clock: Clock,
) {
    suspend fun begin(): Boolean = runCatchingNonCancel { machine.beginDeposit() }.isSuccess

    suspend fun progress(): DepositProgress? = runCatchingNonCancel { machine.depositProgress() }.getOrNull()

    suspend fun settle(cart: Cart, inserted: Yen): CashCheckoutResult {
        require(!cart.isEmpty) { "cart is empty" }
        val id = ids.next()
        val result = settleWithRetry(cart.total, id.value) ?: run {
            val change = maxOf(inserted - cart.total, Yen(0))
            val transaction = Transaction.sale(id, clock.instant(), cart, Payment.Cash(inserted, change))
                .copy(status = TransactionStatus.INCOMPLETE, note = "settle result unknown, ${inserted.amount} inserted")
            save(transaction)
            return CashCheckoutResult.NeedsStaff(transaction)
        }
        return when (result) {
            is SettleResult.Insufficient -> CashCheckoutResult.NeedMore(result.received)
            is SettleResult.Settled -> {
                val sale = Transaction.sale(id, clock.instant(), cart, Payment.Cash(result.received, result.change))
                save(if (result.change > Yen.ZERO) sale.stoppedAtChange() else sale)
                CashCheckoutResult.Paid(sale)
            }
            is SettleResult.Failed -> {
                val transaction = Transaction.sale(id, clock.instant(), cart, Payment.Cash(result.received, result.change))
                    .copy(status = TransactionStatus.INCOMPLETE, note = "stopped at ${result.stage}")
                save(transaction)
                CashCheckoutResult.NeedsStaff(transaction)
            }
        }
    }

    suspend fun payChange(sale: Transaction): Boolean {
        val change = (sale.payment as? Payment.Cash)?.change ?: return true
        if (change == Yen.ZERO) return true
        val result = payChangeWithRetry(change, sale.id.value) ?: return false
        val paid = result.ok && result.dispensed == change
        save(
            if (paid) sale
            else sale.copy(
                status = TransactionStatus.INCOMPLETE,
                note = "change dispensed ${result.dispensed.amount} of ${change.amount}",
            ),
        )
        return paid
    }

    /** Records a sale whose deposit ended without being settled, with the amount last seen inserted. */
    suspend fun lost(cart: Cart, inserted: Yen): Transaction {
        val transaction = Transaction.sale(ids.next(), clock.instant(), cart, Payment.Cash(inserted, Yen(0)))
            .copy(status = TransactionStatus.INCOMPLETE, note = "deposit lost, ${inserted.amount} inserted")
        save(transaction)
        return transaction
    }

    suspend fun cancel(cart: Cart, inserted: Yen): CashCancelResult {
        val id = ids.next()
        val result = cancelWithRetry(id.value)
        val (stage, received, returned) = when (result) {
            null -> Triple("cancel", inserted, Yen(0))
            is CancelResult.Returned -> when {
                result.received < inserted -> Triple("cancel, received less than inserted", inserted, result.returned)
                result.dispenseOk && result.returned == result.received -> return CashCancelResult.Returned
                else -> Triple("cancel return", result.received, result.returned)
            }
            is CancelResult.Failed -> Triple("cancel ${result.stage}", result.received, result.returned)
        }
        if (!cart.isEmpty) {
            val transaction = Transaction.sale(id, clock.instant(), cart, Payment.Cash(received, Yen(0)))
                .copy(status = TransactionStatus.INCOMPLETE, note = "stopped at $stage, returned ${returned.amount} of ${received.amount}")
            save(transaction)
        }
        return CashCancelResult.NeedsStaff(received, returned)
    }

    private suspend fun cancelWithRetry(key: String): CancelResult? {
        repeat(SETTLE_ATTEMPTS) {
            runCatchingNonCancel { machine.cancelDeposit(key) }.onSuccess { return it }
        }
        return null
    }

    private fun Transaction.stoppedAtChange() =
        copy(status = TransactionStatus.INCOMPLETE, note = "stopped at dispense")

    private suspend fun payChangeWithRetry(change: Yen, key: String): ChangeResult? {
        repeat(SETTLE_ATTEMPTS) {
            runCatchingNonCancel { machine.payChange(change, key) }.onSuccess { return it }
        }
        return null
    }

    // Retries reuse the same idempotency key so the server settles at most once.
    private suspend fun settleWithRetry(total: Yen, key: String): SettleResult? {
        repeat(SETTLE_ATTEMPTS) {
            runCatchingNonCancel { machine.settle(total, key) }.onSuccess { return it }
        }
        return null
    }

    private suspend fun save(transaction: Transaction) {
        repeat(SAVE_ATTEMPTS) {
            if (runCatchingNonCancel { transactions.save(transaction) }.isSuccess) return
        }
    }

    private inline fun <T> runCatchingNonCancel(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    private companion object {
        const val SETTLE_ATTEMPTS = 3
        const val SAVE_ATTEMPTS = 3
    }
}
