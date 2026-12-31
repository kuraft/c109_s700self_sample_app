package com.kuraft.s700self.app.ui.staff

import com.kuraft.s700self.domain.cashbox.CashBox
import com.kuraft.s700self.domain.cashbox.CashBoxStatus
import com.kuraft.s700self.domain.cashbox.CashInventory
import com.kuraft.s700self.domain.cashbox.CollectTarget
import com.kuraft.s700self.domain.cashbox.Dispensed
import com.kuraft.s700self.domain.cashbox.ManageCashBox
import com.kuraft.s700self.domain.cashbox.ResetResult
import com.kuraft.s700self.domain.money.Yen
import com.kuraft.s700self.domain.payment.CancelResult
import com.kuraft.s700self.domain.payment.CashMachine
import com.kuraft.s700self.domain.payment.ChangeResult
import com.kuraft.s700self.domain.payment.DepositProgress
import com.kuraft.s700self.domain.payment.SettleResult
import com.kuraft.s700self.domain.transaction.Transaction
import com.kuraft.s700self.domain.transaction.TransactionId
import com.kuraft.s700self.domain.transaction.TransactionRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.time.Clock

@OptIn(ExperimentalCoroutinesApi::class)
class CashBoxViewModelTest {
    private class Box : CashBox {
        var supplied = Yen(0)
        var failWithdraw = false
        var controlLost = false
        var failTakeControl = false
        override suspend fun status() = CashBoxStatus(CashInventory(mapOf(1000 to 2L), Yen(2000)), controlLost)
        override suspend fun takeControl() {
            if (failTakeControl) throw IOException("down")
            controlLost = false
        }
        override suspend fun beginSupply() = Unit
        override suspend fun supplyCounts() = CashInventory(emptyMap(), supplied)
        override suspend fun endSupply() = CashInventory(emptyMap(), supplied)
        override suspend fun collect(target: CollectTarget, idempotencyKey: String) = Dispensed(Yen(500), true)
        override suspend fun commitDeposit(idempotencyKey: String) = Yen(10000)
        override suspend fun withdraw(amount: Yen, idempotencyKey: String): Dispensed {
            if (failWithdraw) throw IOException("down")
            return Dispensed(amount, true)
        }
        var reset: ResetResult = ResetResult.MachineReset
        override suspend fun reset(idempotencyKey: String) = reset
    }

    private object Machine : CashMachine {
        override suspend fun beginDeposit() = Unit
        override suspend fun depositProgress() = DepositProgress(true, Yen(10000), null)
        override suspend fun settle(total: Yen, idempotencyKey: String): SettleResult = error("unused")
        override suspend fun payChange(amount: Yen, idempotencyKey: String): ChangeResult = error("unused")
        override suspend fun cancelDeposit(idempotencyKey: String): CancelResult = error("unused")
    }

    private class Transactions : TransactionRepository {
        val saved = mutableListOf<Transaction>()
        override fun observeRecent(limit: Int) = MutableStateFlow(saved.toList())
        override suspend fun get(id: TransactionId) = null
        override suspend fun save(transaction: Transaction) {
            saved += transaction
        }
        override suspend fun between(from: java.time.Instant, until: java.time.Instant) = emptyList<Transaction>()
    }

    private val dispatcher = UnconfinedTestDispatcher()
    private val box = Box()
    private val transactions = Transactions()
    private lateinit var vm: CashBoxViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        vm = CashBoxViewModel(ManageCashBox(box, Machine, transactions, { TransactionId("t") }, Clock.systemUTC()))
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun supplyShowsCountsAndResult() {
        vm.startSupply()
        box.supplied = Yen(3500)
        dispatcher.scheduler.advanceTimeBy(1_100)
        assertEquals(Yen(3500), vm.state.value.counting)
        vm.finishSupply()
        assertNull(vm.state.value.counting)
        assertEquals(CashResult.Supplied(Yen(3500)), vm.state.value.result)
    }

    @Test
    fun depositIsRecorded() {
        vm.startDeposit()
        vm.commitDeposit()
        assertEquals(CashResult.Deposited(Yen(10000)), vm.state.value.result)
        assertEquals(1, transactions.saved.size)
    }

    @Test
    fun failedWithdrawShowsFailure() {
        box.failWithdraw = true
        vm.withdraw(Yen(1000))
        assertEquals(CashResult.Failed, vm.state.value.result)
        assertEquals(false, vm.state.value.busy)
    }

    @Test
    fun resetShowsResultAndReloadsInventory() {
        box.reset = ResetResult.DepositReturned(Yen(1500), Yen(1500))
        vm.reset()
        assertEquals(CashResult.Reset(ResetResult.DepositReturned(Yen(1500), Yen(1500))), vm.state.value.result)
        assertEquals(Yen(2000), vm.state.value.inventory?.total)
        assertEquals(emptyList<Transaction>(), transactions.saved)
    }

    @Test
    fun takeControlClearsLostState() {
        box.controlLost = true
        vm.refresh()
        assertEquals(true, vm.state.value.controlLost)
        vm.takeControl()
        assertEquals(false, vm.state.value.controlLost)
        assertNull(vm.state.value.result)
    }

    @Test
    fun failedTakeControlKeepsLostState() {
        box.controlLost = true
        box.failTakeControl = true
        vm.refresh()
        vm.takeControl()
        assertEquals(true, vm.state.value.controlLost)
        assertEquals(CashResult.Failed, vm.state.value.result)
    }
}
