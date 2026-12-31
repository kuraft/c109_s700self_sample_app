package com.kuraft.s700self.app.ui.staff

import com.kuraft.s700self.domain.cashbox.CashBox
import com.kuraft.s700self.domain.cashbox.CashBoxStatus
import com.kuraft.s700self.domain.cashbox.CashInventory
import com.kuraft.s700self.domain.cashbox.CollectTarget
import com.kuraft.s700self.domain.cashbox.Dispensed
import com.kuraft.s700self.domain.money.TaxRate
import com.kuraft.s700self.domain.cashbox.ResetResult
import com.kuraft.s700self.domain.money.Yen
import com.kuraft.s700self.domain.refund.CardRefundResult
import com.kuraft.s700self.domain.refund.CardRefunds
import com.kuraft.s700self.domain.receipt.PrintReceipt
import com.kuraft.s700self.domain.refund.RefundSale
import com.kuraft.s700self.domain.product.ManageProducts
import com.kuraft.s700self.domain.product.ObserveCatalog
import com.kuraft.s700self.domain.product.Product
import com.kuraft.s700self.domain.product.ProductId
import com.kuraft.s700self.domain.product.ProductRepository
import com.kuraft.s700self.domain.settings.SettingsRepository
import com.kuraft.s700self.domain.settings.StoreSettings
import com.kuraft.s700self.domain.staff.StaffPin
import com.kuraft.s700self.domain.transaction.Transaction
import com.kuraft.s700self.domain.transaction.TransactionId
import com.kuraft.s700self.domain.transaction.TransactionRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class StaffViewModelTest {
    private class Settings : SettingsRepository {
        val flow = MutableStateFlow(StoreSettings("店", null))
        override fun observe() = flow
        override suspend fun current() = flow.value
        override suspend fun save(settings: StoreSettings) {
            flow.value = settings
        }
    }

    private class Products : ProductRepository {
        val flow = MutableStateFlow<List<Product>>(emptyList())
        override fun observeAll(): Flow<List<Product>> = flow
        override suspend fun save(product: Product) {
            flow.value = flow.value.filterNot { it.id == product.id } + product
        }
        override suspend fun delete(id: ProductId) {
            flow.value = flow.value.filterNot { it.id == id }
        }
    }

    private class NoTransactions : TransactionRepository {
        override fun observeRecent(limit: Int): Flow<List<Transaction>> = emptyFlow()
        override suspend fun get(id: TransactionId): Transaction? = null
        override suspend fun save(transaction: Transaction) = Unit
        override suspend fun between(from: java.time.Instant, until: java.time.Instant) = emptyList<Transaction>()
    }

    private object NoCardRefunds : CardRefunds {
        override suspend fun refund(paymentIntentId: String, clientSecret: String, amount: Yen) =
            CardRefundResult.Failed("unused")
        override suspend fun refundedAmount(paymentIntentId: String, clientSecret: String): Yen? = null
    }

    private object NoCashBox : CashBox {
        override suspend fun status() = CashBoxStatus(CashInventory(emptyMap(), Yen(0)), false)
        override suspend fun takeControl() = Unit
        override suspend fun beginSupply() = Unit
        override suspend fun supplyCounts() = CashInventory(emptyMap(), Yen(0))
        override suspend fun endSupply() = CashInventory(emptyMap(), Yen(0))
        override suspend fun collect(target: CollectTarget, idempotencyKey: String) = Dispensed(Yen(0), true)
        override suspend fun commitDeposit(idempotencyKey: String) = Yen(0)
        override suspend fun withdraw(amount: Yen, idempotencyKey: String) = Dispensed(Yen(0), true)
        override suspend fun reset(idempotencyKey: String): ResetResult = ResetResult.MachineReset
    }

    private val settings = Settings()
    private val products = Products()
    private var clock = 0L
    private lateinit var vm: StaffViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        var n = 0
        vm = StaffViewModel(
            StaffPin(settings),
            settings,
            ObserveCatalog(products),
            ManageProducts(products) { ProductId("p${n++}") },
            NoTransactions(),
            RefundSale(NoCardRefunds, NoCashBox, NoTransactions()),
            PrintReceipt({ }, settings, ZoneId.of("Asia/Tokyo")),
        ) { clock }
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun menuIsReachableOnlyWithPin() {
        vm.open()
        vm.show(StaffScreen.Products)
        assertEquals(StaffScreen.Pin, vm.state.value.screen)
        vm.submitPin("9999")
        assertTrue(vm.state.value.pinError)
        vm.submitPin(StaffPin.DEFAULT_PIN)
        assertEquals(StaffScreen.Menu, vm.state.value.screen)
        vm.back()
        assertFalse(vm.state.value.open)
    }

    @Test
    fun savingNewProductReturnsToList() {
        vm.open()
        vm.submitPin(StaffPin.DEFAULT_PIN)
        vm.show(StaffScreen.ProductEdit(null))
        vm.saveProduct(null, "コーヒー", 300, TaxRate.REDUCED)
        assertEquals(StaffScreen.Products, vm.state.value.screen)
        assertEquals(listOf("コーヒー"), vm.catalog.value.all.map { it.name })
    }

    @Test
    fun pinChangeValidates() = runTest {
        assertEquals(PinChange.Invalid, vm.changePin("12", "12"))
        assertEquals(PinChange.Mismatch, vm.changePin("1234", "1235"))
        assertEquals(PinChange.Changed, vm.changePin("1234", "1234"))
        assertEquals("店", settings.flow.value.storeName)
    }

    @Test
    fun repeatedWrongPinsLockEntry() {
        vm.open()
        repeat(5) { vm.submitPin("9999") }
        vm.submitPin(StaffPin.DEFAULT_PIN)
        assertEquals(StaffScreen.Pin, vm.state.value.screen)
        clock += 30_000
        vm.submitPin(StaffPin.DEFAULT_PIN)
        assertEquals(StaffScreen.Menu, vm.state.value.screen)
    }

    @Test
    fun sessionEndsOnlyAfterPin() = runTest {
        val ended = mutableListOf<Unit>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) { vm.sessionEnded.collect { ended += it } }
        vm.open()
        vm.close()
        assertEquals(0, ended.size)
        vm.open()
        vm.submitPin(StaffPin.DEFAULT_PIN)
        vm.close()
        assertEquals(1, ended.size)
        job.cancel()
    }
}
