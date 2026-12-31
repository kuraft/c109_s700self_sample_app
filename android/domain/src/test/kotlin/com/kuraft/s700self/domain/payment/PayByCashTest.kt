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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.Clock

class PayByCashTest {
    private class FakeMachine(
        var cancel: () -> CancelResult = { error("unused") },
        var change: () -> ChangeResult = { error("unused") },
        var result: () -> SettleResult = { error("unused") },
    ) : CashMachine {
        val keys = mutableListOf<String>()
        val changes = mutableListOf<Yen>()
        override suspend fun beginDeposit() = Unit
        override suspend fun depositProgress() = DepositProgress(true, Yen(0), null)
        override suspend fun settle(total: Yen, idempotencyKey: String): SettleResult {
            keys += idempotencyKey
            return result()
        }
        override suspend fun payChange(amount: Yen, idempotencyKey: String): ChangeResult {
            keys += idempotencyKey
            changes += amount
            return change()
        }
        override suspend fun cancelDeposit(idempotencyKey: String): CancelResult {
            keys += idempotencyKey
            return cancel()
        }
    }

    private val cart = Cart().add(Product(ProductId("c"), "coffee", Yen(760), TaxRate.STANDARD, null, 0))
    private val transactions = FakeTransactions()
    private fun payByCash(machine: CashMachine) = PayByCash(machine, transactions, { TransactionId("t1") }, Clock.systemUTC())

    private val settled = SettleResult.Settled(Yen(1000), Yen(240))

    @Test
    fun settledWithoutChangeIsRecordedAsCompleted() = runTest {
        val machine = FakeMachine { SettleResult.Settled(Yen(760), Yen(0)) }
        val pay = payByCash(machine)
        val result = pay.settle(cart, Yen(1000)) as CashCheckoutResult.Paid

        assertEquals(listOf(result.transaction), transactions.saved.value)
        assertEquals(TransactionStatus.COMPLETED, result.transaction.status)
        assertTrue(pay.payChange(result.transaction))
        assertTrue(machine.changes.isEmpty())
    }

    @Test
    fun settleDoesNotWaitForChange() = runTest {
        val machine = FakeMachine { settled }
        val result = payByCash(machine).settle(cart, Yen(1000)) as CashCheckoutResult.Paid

        assertEquals(Payment.Cash(Yen(1000), Yen(240)), result.transaction.payment)
        assertEquals(TransactionStatus.COMPLETED, result.transaction.status)
        assertTrue(machine.changes.isEmpty())
        val recorded = transactions.saved.value.single()
        assertEquals(TransactionStatus.INCOMPLETE, recorded.status)
        assertEquals("stopped at dispense", recorded.note)
    }

    @Test
    fun paidChangeCompletesTheRecord() = runTest {
        val machine = FakeMachine(change = { ChangeResult(Yen(240), true) }) { settled }
        val pay = payByCash(machine)
        val sale = (pay.settle(cart, Yen(1000)) as CashCheckoutResult.Paid).transaction

        assertTrue(pay.payChange(sale))
        assertEquals(listOf(sale), transactions.saved.value)
        assertEquals(listOf(Yen(240)), machine.changes)
        assertEquals(listOf("t1", "t1"), machine.keys)
    }

    @Test
    fun insufficientRecordsNothing() = runTest {
        val result = payByCash(FakeMachine { SettleResult.Insufficient(Yen(500)) }).settle(cart, Yen(1000))
        assertEquals(CashCheckoutResult.NeedMore(Yen(500)), result)
        assertTrue(transactions.saved.value.isEmpty())
    }

    @Test
    fun shortChangeIsIncomplete() = runTest {
        val pay = payByCash(FakeMachine(change = { ChangeResult(Yen(200), true) }) { settled })
        val sale = (pay.settle(cart, Yen(1000)) as CashCheckoutResult.Paid).transaction

        assertFalse(pay.payChange(sale))
        val t = transactions.saved.value.single()
        assertEquals(TransactionStatus.INCOMPLETE, t.status)
        assertEquals("change dispensed 200 of 240", t.note)
    }

    @Test
    fun changeWithDiscrepancyIsIncomplete() = runTest {
        val pay = payByCash(FakeMachine(change = { ChangeResult(Yen(240), false) }) { settled })
        val sale = (pay.settle(cart, Yen(1000)) as CashCheckoutResult.Paid).transaction

        assertFalse(pay.payChange(sale))
        assertEquals(TransactionStatus.INCOMPLETE, transactions.saved.value.single().status)
    }

    @Test
    fun unreachableServerWhilePayingChangeStaysStoppedAtDispense() = runTest {
        val machine = FakeMachine(change = { throw IOException("down") }) { settled }
        val pay = payByCash(machine)
        val sale = (pay.settle(cart, Yen(1000)) as CashCheckoutResult.Paid).transaction

        assertFalse(pay.payChange(sale))
        assertEquals("stopped at dispense", transactions.saved.value.single().note)
        assertEquals(List(4) { "t1" }, machine.keys)
    }

    @Test
    fun failedStageIsRecorded() = runTest {
        val result = payByCash(FakeMachine { SettleResult.Failed("end", Yen(1000), Yen(240)) }).settle(cart, Yen(1000))
        val t = (result as CashCheckoutResult.NeedsStaff).transaction!!
        assertEquals("stopped at end", t.note)
        assertEquals(listOf(t), transactions.saved.value)
    }

    @Test
    fun unreachableServerNeedsStaffAndRecordsTheCart() = runTest {
        val result = payByCash(FakeMachine { throw IOException("down") }).settle(cart, Yen(1000))
        val t = (result as CashCheckoutResult.NeedsStaff).transaction!!
        assertEquals(TransactionStatus.INCOMPLETE, t.status)
        assertEquals("settle result unknown, 1000 inserted", t.note)
        assertEquals(Payment.Cash(Yen(1000), Yen(240)), t.payment)
        assertEquals(cart.total, t.total)
        assertEquals(listOf(t), transactions.saved.value)
    }

    @Test
    fun transientSettleFailureIsRetriedWithSameKey() = runTest {
        var calls = 0
        val machine = FakeMachine {
            if (calls++ == 0) throw IOException("timeout")
            settled
        }
        val result = payByCash(machine).settle(cart, Yen(1000))
        assertTrue(result is CashCheckoutResult.Paid)
        assertEquals(listOf("t1", "t1"), machine.keys)
    }

    @Test
    fun cancelReturningEverythingRecordsNothing() = runTest {
        val result = payByCash(FakeMachine(cancel = { CancelResult.Returned(Yen(1000), Yen(1000)) })).cancel(cart, Yen(1000))
        assertEquals(CashCancelResult.Returned, result)
        assertTrue(transactions.saved.value.isEmpty())
    }

    @Test
    fun cancelReturningLessIsIncomplete() = runTest {
        val machine = FakeMachine(cancel = { CancelResult.Returned(Yen(3000), Yen(1000)) })
        val result = payByCash(machine).cancel(cart, Yen(1000))
        assertEquals(CashCancelResult.NeedsStaff(Yen(3000), Yen(1000)), result)
        val t = transactions.saved.value.single()
        assertEquals(TransactionStatus.INCOMPLETE, t.status)
        assertEquals("stopped at cancel return, returned 1000 of 3000", t.note)
    }

    @Test
    fun cancelRetriesWithSameKey() = runTest {
        var calls = 0
        val machine = FakeMachine(cancel = {
            if (++calls < 2) throw IOException("down")
            CancelResult.Returned(Yen(1000), Yen(1000))
        })
        assertEquals(CashCancelResult.Returned, payByCash(machine).cancel(cart, Yen(1000)))
        assertEquals(listOf("t1", "t1"), machine.keys)
    }
}
