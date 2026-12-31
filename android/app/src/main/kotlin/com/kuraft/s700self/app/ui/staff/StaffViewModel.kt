package com.kuraft.s700self.app.ui.staff

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kuraft.s700self.domain.money.TaxRate
import com.kuraft.s700self.domain.money.Yen
import com.kuraft.s700self.domain.product.Catalog
import com.kuraft.s700self.domain.product.ManageProducts
import com.kuraft.s700self.domain.product.ObserveCatalog
import com.kuraft.s700self.domain.product.ProductId
import com.kuraft.s700self.domain.receipt.PrintReceipt
import com.kuraft.s700self.domain.refund.RefundOutcome
import com.kuraft.s700self.domain.refund.RefundSale
import com.kuraft.s700self.domain.settings.SettingsRepository
import com.kuraft.s700self.domain.settings.StoreSettings
import com.kuraft.s700self.domain.staff.StaffPin
import com.kuraft.s700self.domain.transaction.Transaction
import com.kuraft.s700self.domain.transaction.TransactionRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface StaffScreen {
    data object Pin : StaffScreen
    data object Menu : StaffScreen
    data object History : StaffScreen
    data class Detail(val transaction: Transaction) : StaffScreen
    data object Products : StaffScreen
    data class ProductEdit(val id: ProductId?) : StaffScreen
    data object Placement : StaffScreen
    data object Store : StaffScreen
    data object Connections : StaffScreen
    data object CashMachine : StaffScreen
    data object CashSupply : StaffScreen
    data object CashCollect : StaffScreen
    data object CashDeposit : StaffScreen
    data object CashWithdraw : StaffScreen
    data object Sales : StaffScreen
    data object Backup : StaffScreen
}

data class StaffUiState(
    val open: Boolean = false,
    val screen: StaffScreen = StaffScreen.Pin,
    val pinError: Boolean = false,
    val refunding: Boolean = false,
    val refundResult: RefundOutcome? = null,
    val reprinting: Boolean = false,
    val reprintResult: Boolean? = null,
)

enum class PinChange { Changed, Invalid, Mismatch }

class StaffViewModel(
    private val staffPin: StaffPin,
    private val settingsRepository: SettingsRepository,
    observeCatalog: ObserveCatalog,
    private val manageProducts: ManageProducts,
    transactions: TransactionRepository,
    private val refundSale: RefundSale,
    private val printReceipt: PrintReceipt,
    private val now: () -> Long = System::currentTimeMillis,
) : ViewModel() {
    private val _state = MutableStateFlow(StaffUiState())
    val state: StateFlow<StaffUiState> = _state.asStateFlow()

    private val _sessionEnded = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    val sessionEnded: SharedFlow<Unit> = _sessionEnded

    private var pinFailures = 0
    private var lockedUntil = 0L
    private var pending: Job? = null

    val settings: StateFlow<StoreSettings?> =
        settingsRepository.observe().stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val catalog: StateFlow<Catalog> =
        observeCatalog().stateIn(viewModelScope, SharingStarted.Eagerly, Catalog(emptyList(), emptyList()))
    val history: StateFlow<List<Transaction>> =
        transactions.observeRecent(HISTORY_LIMIT).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun open() = _state.update { StaffUiState(open = true) }

    fun close() = end()

    private fun end() {
        val current = _state.value
        if (current.open && current.screen != StaffScreen.Pin) _sessionEnded.tryEmit(Unit)
        _state.value = StaffUiState()
    }

    fun submitPin(pin: String) {
        if (now() < lockedUntil) {
            _state.update { it.copy(pinError = true) }
            return
        }
        viewModelScope.launch {
            val ok = staffPin.verify(pin)
            if (ok) {
                pinFailures = 0
            } else if (++pinFailures >= MAX_PIN_FAILURES) {
                pinFailures = 0
                lockedUntil = now() + PIN_LOCK_MILLIS
            }
            _state.update {
                when {
                    !it.open || it.screen != StaffScreen.Pin -> it
                    ok -> it.copy(screen = StaffScreen.Menu, pinError = false)
                    else -> it.copy(pinError = true)
                }
            }
        }
    }

    fun show(screen: StaffScreen) =
        _state.update { if (it.screen == StaffScreen.Pin) it else it.copy(screen = screen, refundResult = null, reprintResult = null) }

    fun back() {
        when (_state.value.screen) {
            StaffScreen.Pin, StaffScreen.Menu -> end()
            is StaffScreen.Detail -> _state.update {
                if (it.refunding) it else it.copy(screen = StaffScreen.History, refundResult = null, reprintResult = null)
            }
            is StaffScreen.ProductEdit -> _state.update { it.copy(screen = StaffScreen.Products) }
            StaffScreen.CashSupply, StaffScreen.CashCollect, StaffScreen.CashDeposit, StaffScreen.CashWithdraw ->
                _state.update { it.copy(screen = StaffScreen.CashMachine) }
            else -> _state.update { it.copy(screen = StaffScreen.Menu) }
        }
    }

    fun saveProduct(id: ProductId?, name: String, price: Long, taxRate: TaxRate) {
        if (name.isBlank() || price <= 0) return
        runOnce {
            val existing = id?.let { pid -> catalog.value.all.firstOrNull { it.id == pid } }
            when {
                id == null -> manageProducts.add(name, Yen(price), taxRate)
                existing != null -> manageProducts.update(existing.copy(name = name, price = Yen(price), taxRate = taxRate))
                else -> Unit // deleted meanwhile: do not resurrect it as a new product
            }
        }
    }

    fun deleteProduct(id: ProductId) = runOnce { manageProducts.delete(id) }

    fun arrange(order: List<ProductId>, featured: List<ProductId?>) {
        if (featured.size > Catalog.MAX_FEATURED || featured.filterNotNull().let { it.size != it.toSet().size }) return
        runOnce { manageProducts.arrange(order, featured) }
    }

    fun canRefund(transaction: Transaction) = refundSale.canRefund(transaction)

    fun refund(transaction: Transaction) {
        val s = _state.value
        if (s.refunding || s.screen !is StaffScreen.Detail || !refundSale.canRefund(transaction)) return
        _state.update { it.copy(refunding = true, refundResult = null) }
        viewModelScope.launch {
            val outcome = refundSale(transaction)
            _state.update {
                val updated = when (outcome) {
                    is RefundOutcome.Refunded -> outcome.transaction
                    is RefundOutcome.ShortChange -> outcome.transaction
                    is RefundOutcome.Unknown -> outcome.transaction
                    is RefundOutcome.Failed, RefundOutcome.CardUnavailable -> null
                }
                val screen = if (updated != null && it.screen == StaffScreen.Detail(transaction)) StaffScreen.Detail(updated) else it.screen
                it.copy(screen = screen, refunding = false, refundResult = outcome)
            }
        }
    }

    private fun runOnce(edit: suspend () -> Unit) {
        if (pending?.isActive == true) return
        val screen = _state.value.screen
        pending = viewModelScope.launch {
            edit()
            if (_state.value.screen == screen) back()
        }
    }

    fun saveStore(name: String, registrationNumber: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            settingsRepository.save(
                settingsRepository.current().copy(
                    storeName = name.trim(),
                    registrationNumber = registrationNumber.trim().ifEmpty { null },
                ),
            )
        }
    }

    fun canReprint(transaction: Transaction) = printReceipt.canPrint(transaction)

    fun reprint(transaction: Transaction) {
        if (_state.value.reprinting) return
        _state.update { it.copy(reprinting = true, reprintResult = null) }
        viewModelScope.launch {
            val ok = printReceipt(transaction, reprint = true)
            _state.update {
                val sameDetail = (it.screen as? StaffScreen.Detail)?.transaction?.id == transaction.id
                it.copy(reprinting = false, reprintResult = if (sameDetail) ok else it.reprintResult)
            }
        }
    }

    suspend fun changePin(pin: String, confirm: String): PinChange = when {
        !StaffPin.isValid(pin) -> PinChange.Invalid
        pin != confirm -> PinChange.Mismatch
        else -> {
            staffPin.change(pin)
            PinChange.Changed
        }
    }

    private companion object {
        const val HISTORY_LIMIT = 200
        const val MAX_PIN_FAILURES = 5
        const val PIN_LOCK_MILLIS = 30_000L
    }
}
