package com.kuraft.s700self.domain.cashbox

import com.kuraft.s700self.domain.money.Yen
import com.kuraft.s700self.domain.payment.CashMachine
import com.kuraft.s700self.domain.payment.DepositProgress
import com.kuraft.s700self.domain.transaction.Transaction
import com.kuraft.s700self.domain.transaction.TransactionId
import com.kuraft.s700self.domain.transaction.TransactionIdGenerator
import com.kuraft.s700self.domain.transaction.TransactionKind
import com.kuraft.s700self.domain.transaction.TransactionRepository
import com.kuraft.s700self.domain.transaction.TransactionStatus
import kotlinx.coroutines.CancellationException
import java.time.Clock

class ManageCashBox(
    private val box: CashBox,
    private val machine: CashMachine,
    private val transactions: TransactionRepository,
    private val ids: TransactionIdGenerator,
    private val clock: Clock,
) {
    suspend fun status(): CashBoxStatus = box.status()

    suspend fun takeControl() = box.takeControl()

    suspend fun beginSupply() = box.beginSupply()

    suspend fun supplyCounts(): CashInventory = box.supplyCounts()

    suspend fun endSupply(): CashInventory = box.endSupply()

    suspend fun collect(target: CollectTarget): Dispensed = box.collect(target, ids.next().value)

    suspend fun beginDeposit() = machine.beginDeposit()

    suspend fun depositProgress(): DepositProgress = machine.depositProgress()

    suspend fun commitDeposit(): Transaction {
        val id = ids.next()
        val received = recordingUnknown(id, TransactionKind.DEPOSIT, Yen(0)) { box.commitDeposit(id.value) }
        return record(Transaction.cashMovement(id, clock.instant(), TransactionKind.DEPOSIT, received))
    }

    suspend fun withdraw(amount: Yen): Transaction {
        require(amount.amount > 0) { "amount must be positive" }
        val id = ids.next()
        val dispensed = recordingUnknown(id, TransactionKind.WITHDRAWAL, amount) { box.withdraw(amount, id.value) }
        val transaction = Transaction.cashMovement(id, clock.instant(), TransactionKind.WITHDRAWAL, dispensed.amount)
        val complete = dispensed.ok && dispensed.amount == amount
        return record(
            if (complete) {
                transaction
            } else {
                transaction.copy(status = TransactionStatus.INCOMPLETE, note = "withdrew ${dispensed.amount.amount} of ${amount.amount}")
            },
        )
    }

    /** Money the reset leaves in the machine is recorded as an incomplete deposit. */
    suspend fun reset(): ResetResult {
        val id = ids.next()
        val result = box.reset(id.value)
        val (received, returned, note) = when (result) {
            is ResetResult.DepositReturned -> Triple(result.received, result.returned, "reset")
            is ResetResult.DepositFailed ->
                if (result.stage in ENDED_STAGES) Triple(result.received, result.returned, "reset failed at ${result.stage}") else null
            else -> null
        } ?: return result
        val kept = received - returned
        if (kept.amount > 0) {
            record(
                Transaction.cashMovement(id, clock.instant(), TransactionKind.DEPOSIT, kept)
                    .copy(status = TransactionStatus.INCOMPLETE, note = "$note: returned ${returned.amount} of ${received.amount}"),
            )
        }
        return result
    }

    private suspend fun <T> recordingUnknown(id: TransactionId, kind: TransactionKind, amount: Yen, call: suspend () -> T): T =
        try {
            call()
        } catch (e: CancellationException) {
            throw e
        } catch (e: CashMachineRefusedException) {
            throw e
        } catch (e: Exception) {
            val unknown = Transaction.cashMovement(id, clock.instant(), kind, amount)
                .copy(status = TransactionStatus.INCOMPLETE, note = "result unknown: ${e.message}")
            runCatching { transactions.save(unknown) }
            throw e
        }

    private suspend fun record(transaction: Transaction): Transaction {
        transactions.save(transaction)
        return transaction
    }

    private companion object {
        val ENDED_STAGES = setOf("end", "dispense")
    }
}
