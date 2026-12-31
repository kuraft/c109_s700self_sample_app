package com.kuraft.s700self.app.ui.customer

import com.kuraft.s700self.domain.money.Yen
import com.kuraft.s700self.domain.payment.CardDetails
import com.kuraft.s700self.domain.payment.CardIntent
import com.kuraft.s700self.domain.payment.CardPayments
import com.kuraft.s700self.domain.payment.CardResult
import com.kuraft.s700self.domain.payment.CancelResult
import com.kuraft.s700self.domain.payment.CashMachine
import com.kuraft.s700self.domain.payment.ChangeResult
import com.kuraft.s700self.domain.payment.DepositProgress
import com.kuraft.s700self.domain.payment.PayByCard
import com.kuraft.s700self.domain.payment.PayByCash
import com.kuraft.s700self.domain.payment.SettleResult
import com.kuraft.s700self.domain.product.ObserveCatalog
import com.kuraft.s700self.domain.receipt.PrintReceipt
import com.kuraft.s700self.domain.receipt.Receipt
import com.kuraft.s700self.domain.receipt.ReceiptPrinter
import com.kuraft.s700self.domain.settings.SettingsRepository
import com.kuraft.s700self.domain.settings.StoreSettings
import com.kuraft.s700self.domain.product.Product
import com.kuraft.s700self.domain.product.ProductId
import com.kuraft.s700self.domain.product.ProductRepository
import com.kuraft.s700self.domain.transaction.Payment
import com.kuraft.s700self.domain.transaction.Transaction
import com.kuraft.s700self.domain.transaction.TransactionId
import com.kuraft.s700self.domain.transaction.TransactionRepository
import com.kuraft.s700self.domain.transaction.TransactionStatus
import java.time.Clock
import java.time.ZoneId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CheckoutViewModelTest {
    private class FakeProducts(initial: List<Product>) : ProductRepository {
        val flow = MutableStateFlow(initial)
        override fun observeAll(): Flow<List<Product>> = flow
        override suspend fun save(product: Product) = flow.update { list -> list.filterNot { it.id == product.id } + product }
        override suspend fun delete(id: ProductId) = flow.update { list -> list.filterNot { it.id == id } }
    }

    private class FakeCards : CardPayments {
        val results = ArrayDeque<CardResult>()
        var created = 0
        var canceled = 0
        override suspend fun create(amount: Yen) = CardIntent("pi", "secret", amount).also { created++ }
        override suspend fun process(intent: CardIntent) = results.removeFirst()
        override suspend fun retrieve(intent: CardIntent): CardResult = CardResult.Unknown("offline")
        override suspend fun cancel(intent: CardIntent) {
            canceled++
        }
    }

    private class FakeCash : CashMachine {
        var beginOk = true
        var progress: DepositProgress? = DepositProgress(true, Yen(0), null)
        val settles = ArrayDeque<SettleResult>()
        override suspend fun beginDeposit() {
            check(beginOk)
        }
        override suspend fun depositProgress() = progress ?: error("offline")
        override suspend fun settle(total: Yen, idempotencyKey: String) = settles.removeFirst()
        var change: suspend (Yen) -> ChangeResult = { ChangeResult(it, true) }
        override suspend fun payChange(amount: Yen, idempotencyKey: String) = change(amount)
        var cancel: CancelResult = CancelResult.Returned(Yen(0), Yen(0))
        var cancels = 0
        override suspend fun cancelDeposit(idempotencyKey: String) = cancel.also { cancels++ }
    }

    private class FakeTransactions : TransactionRepository {
        val saved = mutableListOf<Transaction>()
        override fun observeRecent(limit: Int): Flow<List<Transaction>> = MutableStateFlow(saved.toList())
        override suspend fun get(id: TransactionId) = saved.firstOrNull { it.id == id }
        override suspend fun save(transaction: Transaction) {
            saved += transaction
        }
        override suspend fun between(from: java.time.Instant, until: java.time.Instant) = emptyList<Transaction>()
    }

    private val products = FakeProducts(SampleProducts.all)
    private val cards = FakeCards()
    private val cash = FakeCash()
    private val transactions = FakeTransactions()
    private val dispatcher = UnconfinedTestDispatcher()
    private val printed = mutableListOf<Receipt>()
    private val printReceipt = PrintReceipt(
        object : ReceiptPrinter {
            override suspend fun print(receipt: Receipt) {
                printed += receipt
            }
        },
        object : SettingsRepository {
            private val flow = MutableStateFlow(StoreSettings("店", null))
            override fun observe() = flow
            override suspend fun current() = flow.value
            override suspend fun save(settings: StoreSettings) = Unit
        },
        ZoneId.of("Asia/Tokyo"),
    )
    private var alarms = 0
    private lateinit var vm: CheckoutViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        vm = viewModel(completeScreenMillis = Long.MAX_VALUE)
    }

    private fun viewModel(completeScreenMillis: Long): CheckoutViewModel {
        val payByCard = PayByCard(cards, transactions, { TransactionId("t") }, Clock.systemUTC())
        val payByCash = PayByCash(cash, transactions, { TransactionId("c") }, Clock.systemUTC())
        return CheckoutViewModel(ObserveCatalog(products), payByCard, payByCash, { alarms++ }, printReceipt, completeScreenMillis)
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun cannotLeaveForCartWhileEmpty() {
        vm.show(CustomerScreen.Cart)
        assertEquals(CustomerScreen.Home, vm.state.value.screen)
    }

    @Test
    fun removingLastItemOnCartReturnsHome() {
        val p = SampleProducts.all.first()
        vm.add(p)
        vm.show(CustomerScreen.Cart)
        vm.decrement(p.id)
        assertEquals(CustomerScreen.Home, vm.state.value.screen)
    }

    @Test
    fun deletedProductLeavesCart() {
        val p = SampleProducts.all.first()
        vm.add(p)
        products.flow.update { list -> list.filterNot { it.id == p.id } }
        assertTrue(vm.state.value.cart.isEmpty)
    }

    @Test
    fun deletingLastCartProductOnPaymentReturnsHome() {
        val p = SampleProducts.all.first()
        vm.add(p)
        vm.show(CustomerScreen.Cart)
        vm.show(CustomerScreen.PaymentMethod)
        products.flow.update { list -> list.filterNot { it.id == p.id } }
        assertEquals(CustomerScreen.Home, vm.state.value.screen)
    }

    private fun goToPayment() {
        vm.add(SampleProducts.all.first())
        vm.show(CustomerScreen.Cart)
        vm.show(CustomerScreen.PaymentMethod)
    }

    @Test
    fun openingPaymentMethodPreparesCardPayment() {
        goToPayment()
        assertEquals(1, cards.created)

        cards.results += CardResult.Approved(CardDetails("visa", "4242"))
        vm.payByCard()
        assertEquals(CustomerScreen.Complete, vm.state.value.screen)
        assertEquals(1, cards.created)
    }

    @Test
    fun leavingPaymentMethodCancelsPreparedCardPayment() {
        goToPayment()
        vm.show(CustomerScreen.Cart)
        assertEquals(1, cards.canceled)
    }

    @Test
    fun deletingLastCartProductOnPaymentCancelsPreparedCardPayment() {
        val p = SampleProducts.all.first()
        goToPayment()
        products.flow.update { list -> list.filterNot { it.id == p.id } }
        assertEquals(1, cards.canceled)
    }

    @Test
    fun approvedCardPaymentCompletesAndResets() {
        cards.results += CardResult.Approved(CardDetails("visa", "4242"))
        goToPayment()
        vm.payByCard()
        assertEquals(CustomerScreen.Complete, vm.state.value.screen)
        assertEquals(1, transactions.saved.size)
        assertEquals(1, printed.size)

        vm.finish()
        assertEquals(CustomerScreen.Home, vm.state.value.screen)
        assertTrue(vm.state.value.cart.isEmpty)
    }

    @Test
    fun failedCardPaymentReturnsToPaymentMethodWithoutBack() {
        cards.results += CardResult.Failed("declined")
        goToPayment()
        vm.payByCard()
        val s = vm.state.value
        assertEquals(CustomerScreen.PaymentMethod, s.screen)
        assertEquals(PaymentFailure.Card, s.failure)

        vm.show(CustomerScreen.Cart)
        vm.add(SampleProducts.all.last())
        assertEquals(CustomerScreen.PaymentMethod, vm.state.value.screen)
        assertEquals(1, vm.state.value.cart.itemCount)
    }

    private fun insert(yen: Long) {
        cash.progress = DepositProgress(true, Yen(yen), null)
        dispatcher.scheduler.advanceTimeBy(600)
    }

    @Test
    fun canceledCardReadReturnsToPaymentMethodWithoutNotice() {
        cards.results += CardResult.Canceled
        goToPayment()
        vm.payByCard()
        val s = vm.state.value
        assertEquals(CustomerScreen.PaymentMethod, s.screen)
        assertNull(s.failure)
        assertEquals(0, alarms)
    }

    @Test
    fun unknownCardResultCallsStaffAndKeepsIncompleteRecord() {
        cards.results += CardResult.Unknown("network")
        goToPayment()
        vm.payByCard()
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(CustomerScreen.StaffCall, vm.state.value.screen)
        assertEquals(1, alarms)
        assertEquals(TransactionStatus.INCOMPLETE, transactions.saved.single().status)
    }

    @Test
    fun cashConfirmIsIgnoredUntilEnoughInserted() {
        goToPayment()
        vm.payByCash()
        assertEquals(CustomerScreen.CashPayment, vm.state.value.screen)
        val total = vm.state.value.cart.total.amount
        insert(total - 1)
        vm.confirmCash()
        assertEquals(Yen(total - 1), vm.state.value.cash?.inserted)
        assertEquals(CustomerScreen.CashPayment, vm.state.value.screen)
    }

    private fun payCashWithChange(change: Long) {
        goToPayment()
        vm.payByCash()
        val total = vm.state.value.cart.total
        insert(total.amount + change)
        cash.settles += SettleResult.Settled(total + Yen(change), Yen(change))
        vm.confirmCash()
    }

    @Test
    fun cashPaymentWithChangeCompletes() {
        payCashWithChange(500)
        val s = vm.state.value
        assertEquals(CustomerScreen.Complete, s.screen)
        assertFalse(s.changePending)
        assertEquals(1, printed.size)
        assertEquals(TransactionStatus.COMPLETED, transactions.saved.last().status)
        vm.dismissComplete()
        assertEquals(CustomerScreen.Home, vm.state.value.screen)
    }

    @Test
    fun receiptPrintsWithoutWaitingForChangeToBeTaken() {
        val taken = CompletableDeferred<ChangeResult>()
        cash.change = { taken.await() }
        payCashWithChange(500)
        val s = vm.state.value
        assertEquals(CustomerScreen.Complete, s.screen)
        assertEquals(1, printed.size)
        assertTrue(s.changePending)
        assertTrue(s.paymentInProgress)

        vm.dismissComplete()
        assertEquals(CustomerScreen.Complete, vm.state.value.screen)

        taken.complete(ChangeResult(Yen(500), true))
        assertFalse(vm.state.value.paymentInProgress)
        vm.dismissComplete()
        assertEquals(CustomerScreen.Home, vm.state.value.screen)
    }

    @Test
    fun completeScreenStaysUntilChangeIsTaken() {
        vm = viewModel(completeScreenMillis = 5_000)
        val taken = CompletableDeferred<ChangeResult>()
        cash.change = { taken.await() }
        payCashWithChange(500)
        dispatcher.scheduler.advanceTimeBy(60_000)
        assertEquals(CustomerScreen.Complete, vm.state.value.screen)

        taken.complete(ChangeResult(Yen(500), true))
        dispatcher.scheduler.advanceTimeBy(4_000)
        assertEquals(CustomerScreen.Complete, vm.state.value.screen)
        dispatcher.scheduler.advanceTimeBy(2_000)
        assertEquals(CustomerScreen.Home, vm.state.value.screen)
    }

    @Test
    fun unpaidChangeCallsStaff() {
        cash.change = { ChangeResult(Yen(0), false) }
        payCashWithChange(500)
        val s = vm.state.value
        assertEquals(CustomerScreen.StaffCall, s.screen)
        assertFalse(s.paymentInProgress)
        assertEquals(1, alarms)
        assertEquals(1, printed.size)
        assertEquals(TransactionStatus.INCOMPLETE, transactions.saved.last().status)
    }

    @Test
    fun cashInsufficientAtSettleKeepsCollecting() {
        goToPayment()
        vm.payByCash()
        val total = vm.state.value.cart.total
        insert(total.amount)
        cash.settles += SettleResult.Insufficient(total - Yen(100))
        cash.progress = DepositProgress(true, total - Yen(100), null)
        vm.confirmCash()
        val s = vm.state.value
        assertEquals(CustomerScreen.CashPayment, s.screen)
        assertEquals(CashState(inserted = total - Yen(100)), s.cash)
        vm.finish()
    }

    @Test
    fun cashFailureCallsStaff() {
        goToPayment()
        vm.payByCash()
        val total = vm.state.value.cart.total
        insert(total.amount)
        cash.settles += SettleResult.Failed("end", total, Yen(0))
        vm.confirmCash()
        assertEquals(CustomerScreen.StaffCall, vm.state.value.screen)
        assertEquals(1, transactions.saved.size)
        assertEquals(1, alarms)
    }

    @Test
    fun staffCancelsBeforePaymentDiscardsCart() {
        goToPayment()
        assertTrue(vm.state.value.canCancel)
        vm.cancelCheckout()
        val s = vm.state.value
        assertEquals(CustomerScreen.Home, s.screen)
        assertTrue(s.cart.isEmpty)
        assertEquals(1, cards.canceled)
        assertEquals(0, cash.cancels)
    }

    @Test
    fun staffCancelsCashPaymentReturnsMoney() {
        goToPayment()
        vm.payByCash()
        insert(500)
        cash.cancel = CancelResult.Returned(Yen(500), Yen(500))
        vm.cancelCheckout()
        val s = vm.state.value
        assertEquals(CustomerScreen.Home, s.screen)
        assertEquals(null, s.cancelFailure)
        assertEquals(1, cash.cancels)
        assertTrue(transactions.saved.isEmpty())
    }

    @Test
    fun failedCashReturnIsRecordedAndShown() {
        goToPayment()
        vm.payByCash()
        insert(3000)
        cash.cancel = CancelResult.Failed("dispense", Yen(3000), Yen(1000))
        vm.cancelCheckout()
        val s = vm.state.value
        assertEquals(CustomerScreen.Home, s.screen)
        assertEquals(CancelFailure(Yen(3000), Yen(1000)), s.cancelFailure)
        assertEquals("stopped at cancel dispense, returned 1000 of 3000", transactions.saved.single().note)
        vm.staffClosed()
        assertEquals(null, vm.state.value.cancelFailure)
    }

    @Test
    fun cannotCancelWhileCardIsReadOrCashSettles() {
        goToPayment()
        val s = vm.state.value
        assertFalse(s.copy(screen = CustomerScreen.CardPayment).canCancel)
        assertFalse(s.copy(screen = CustomerScreen.CashPayment, cash = CashState(settling = true)).canCancel)
        assertTrue(s.copy(screen = CustomerScreen.CashPayment, cash = CashState()).canCancel)
    }

    @Test
    fun rejectedMoneyAsksToTakeItAndHoldsConfirm() {
        goToPayment()
        vm.payByCash()
        val total = vm.state.value.cart.total
        cash.progress = DepositProgress(true, total, null, rejecting = true)
        dispatcher.scheduler.advanceTimeBy(600)
        assertEquals(CustomerScreen.CashPayment, vm.state.value.screen)
        assertTrue(vm.state.value.cash!!.rejecting)
        vm.confirmCash()
        assertFalse(vm.state.value.cash!!.settling)
        assertEquals(0, alarms)

        insert(total.amount)
        assertFalse(vm.state.value.cash!!.rejecting)
    }

    @Test
    fun lostDepositCallsStaffAndRecordsLastInserted() {
        goToPayment()
        vm.payByCash()
        insert(500)
        cash.progress = DepositProgress(false, Yen(0), null)
        dispatcher.scheduler.advanceTimeBy(600)
        assertEquals(CustomerScreen.CashPayment, vm.state.value.screen)
        dispatcher.scheduler.advanceTimeBy(1_000)
        assertEquals(CustomerScreen.StaffCall, vm.state.value.screen)
        assertEquals(1, alarms)
        val t = transactions.saved.single()
        assertEquals(TransactionStatus.INCOMPLETE, t.status)
        assertEquals(Payment.Cash(Yen(500), Yen(0)), t.payment)
    }

    @Test
    fun lostDepositWithNothingInsertedIsNotRecorded() {
        goToPayment()
        vm.payByCash()
        cash.progress = DepositProgress(false, Yen(0), null)
        dispatcher.scheduler.advanceTimeBy(2_000)
        assertEquals(CustomerScreen.StaffCall, vm.state.value.screen)
        assertTrue(transactions.saved.isEmpty())
    }

    @Test
    fun cancelReturningLessThanInsertedIsNotTakenAsReturned() {
        goToPayment()
        vm.payByCash()
        insert(500)
        cash.cancel = CancelResult.Returned(Yen(0), Yen(0))
        vm.cancelCheckout()
        assertEquals(CancelFailure(Yen(500), Yen(0)), vm.state.value.cancelFailure)
        assertEquals(TransactionStatus.INCOMPLETE, transactions.saved.single().status)
    }

    @Test
    fun cashFaultWhileInsertingCallsStaff() {
        goToPayment()
        vm.payByCash()
        cash.progress = DepositProgress(true, Yen(0), "jam")
        dispatcher.scheduler.advanceTimeBy(600)
        assertEquals(CustomerScreen.StaffCall, vm.state.value.screen)
    }

    @Test
    fun cashUnavailableReturnsToPaymentMethod() {
        cash.beginOk = false
        goToPayment()
        vm.payByCash()
        assertEquals(CustomerScreen.PaymentMethod, vm.state.value.screen)
        assertEquals(PaymentFailure.CashUnavailable, vm.state.value.failure)
    }

    @Test
    fun cashPaymentSurvivesStaffVisit() {
        goToPayment()
        vm.payByCash()
        assertTrue(vm.state.value.paymentInProgress)
        vm.staffClosed()
        insert(300)
        assertEquals(CustomerScreen.CashPayment, vm.state.value.screen)
        assertEquals(Yen(300), vm.state.value.cash?.inserted)
        vm.finish()
        assertFalse(vm.state.value.paymentInProgress)
    }
}
