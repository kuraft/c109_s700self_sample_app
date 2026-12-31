package com.kuraft.s700self.domain.cashbox

import com.kuraft.s700self.domain.money.Yen
import com.kuraft.s700self.domain.payment.CancelResult
import com.kuraft.s700self.domain.payment.CashMachine
import com.kuraft.s700self.domain.payment.ChangeResult
import com.kuraft.s700self.domain.payment.DepositProgress
import com.kuraft.s700self.domain.payment.SettleResult
import com.kuraft.s700self.domain.testing.FakeTransactions
import com.kuraft.s700self.domain.transaction.TransactionId
import com.kuraft.s700self.domain.transaction.TransactionKind
import com.kuraft.s700self.domain.transaction.TransactionStatus
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Clock

class ManageCashBoxTest {
    private class FakeBox : CashBox {
        var dispensed = Dispensed(Yen(0), true)
        var fail = false
        val keys = mutableListOf<String>()
        override suspend fun status() = CashBoxStatus(CashInventory(emptyMap(), Yen(0)), false)
        override suspend fun takeControl() = Unit
        override suspend fun beginSupply() = Unit
        override suspend fun supplyCounts() = CashInventory(emptyMap(), Yen(0))
        override suspend fun endSupply() = CashInventory(mapOf(1000 to 3L), Yen(3000))
        override suspend fun collect(target: CollectTarget, idempotencyKey: String) = dispensed
        override suspend fun commitDeposit(idempotencyKey: String): Yen {
            keys += idempotencyKey
            return Yen(10000)
        }
        override suspend fun withdraw(amount: Yen, idempotencyKey: String): Dispensed {
            keys += idempotencyKey
            if (fail) throw java.io.IOException("timeout")
            return dispensed
        }
        var reset: ResetResult = ResetResult.MachineReset
        override suspend fun reset(idempotencyKey: String): ResetResult {
            keys += idempotencyKey
            return reset
        }
    }

    private object NoMachine : CashMachine {
        override suspend fun beginDeposit() = Unit
        override suspend fun depositProgress() = DepositProgress(true, Yen(0), null)
        override suspend fun settle(total: Yen, idempotencyKey: String): SettleResult = error("unused")
        override suspend fun payChange(amount: Yen, idempotencyKey: String): ChangeResult = error("unused")
        override suspend fun cancelDeposit(idempotencyKey: String): CancelResult = error("unused")
    }

    private val box = FakeBox()
    private val transactions = FakeTransactions()
    private var n = 0
    private val manage = ManageCashBox(box, NoMachine, transactions, { TransactionId("t${n++}") }, Clock.systemUTC())

    @Test
    fun depositIsRecordedWithReceivedAmount() = runTest {
        val t = manage.commitDeposit()
        assertEquals(TransactionKind.DEPOSIT, t.kind)
        assertEquals(Yen(10000), t.total)
        assertEquals(listOf("t0"), box.keys)
        assertEquals(listOf(t), transactions.saved.value)
    }

    @Test
    fun shortWithdrawalIsIncomplete() = runTest {
        box.dispensed = Dispensed(Yen(2000), ok = false)
        val t = manage.withdraw(Yen(3000))
        assertEquals(TransactionKind.WITHDRAWAL, t.kind)
        assertEquals(Yen(2000), t.total)
        assertEquals(TransactionStatus.INCOMPLETE, t.status)
    }

    @Test
    fun fullWithdrawalIsCompleted() = runTest {
        box.dispensed = Dispensed(Yen(3000), ok = true)
        assertEquals(TransactionStatus.COMPLETED, manage.withdraw(Yen(3000)).status)
    }

    @Test
    fun unknownWithdrawalIsRecordedAsIncomplete() = runTest {
        box.fail = true
        runCatching { manage.withdraw(Yen(5000)) }
        val t = transactions.saved.value.single()
        assertEquals(TransactionStatus.INCOMPLETE, t.status)
        assertEquals(Yen(5000), t.total)
    }

    @Test
    fun fullyReturnedResetIsNotRecorded() = runTest {
        box.reset = ResetResult.DepositReturned(Yen(1500), Yen(1500))
        assertEquals(box.reset, manage.reset())
        assertEquals(listOf("t0"), box.keys)
        assertEquals(emptyList<Any>(), transactions.saved.value)
    }

    @Test
    fun moneyLeftByResetIsRecordedAsIncompleteDeposit() = runTest {
        box.reset = ResetResult.DepositFailed("dispense", Yen(3000), Yen(1000))
        manage.reset()
        val t = transactions.saved.value.single()
        assertEquals(TransactionKind.DEPOSIT, t.kind)
        assertEquals(Yen(2000), t.total)
        assertEquals(TransactionStatus.INCOMPLETE, t.status)
    }

    @Test
    fun resetStoppedBeforeEndingIsNotRecorded() = runTest {
        box.reset = ResetResult.DepositFailed("pause", Yen(3000), Yen(0))
        manage.reset()
        assertEquals(emptyList<Any>(), transactions.saved.value)
    }
}
