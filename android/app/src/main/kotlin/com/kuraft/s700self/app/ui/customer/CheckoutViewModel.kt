package com.kuraft.s700self.app.ui.customer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kuraft.s700self.domain.cart.Cart
import com.kuraft.s700self.domain.money.Yen
import com.kuraft.s700self.domain.payment.CardCheckoutResult
import com.kuraft.s700self.domain.payment.CashCancelResult
import com.kuraft.s700self.domain.payment.CashCheckoutResult
import com.kuraft.s700self.domain.payment.PayByCard
import com.kuraft.s700self.domain.payment.PayByCash
import com.kuraft.s700self.domain.product.Catalog
import com.kuraft.s700self.domain.receipt.PrintReceipt
import com.kuraft.s700self.domain.product.ObserveCatalog
import com.kuraft.s700self.domain.product.Product
import com.kuraft.s700self.domain.product.ProductId
import com.kuraft.s700self.domain.transaction.Transaction
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class CustomerScreen { Home, ProductList, Cart, PaymentMethod, CardPayment, CashPayment, Complete, StaffCall }

enum class PaymentFailure { Card, CashUnavailable }

data class CashState(val inserted: Yen = Yen(0), val settling: Boolean = false, val rejecting: Boolean = false)

data class CancelFailure(val received: Yen, val returned: Yen)

data class CheckoutUiState(
    val catalog: Catalog = Catalog(emptyList(), emptyList()),
    val cart: Cart = Cart(),
    val screen: CustomerScreen = CustomerScreen.Home,
    val failure: PaymentFailure? = null,
    val cash: CashState? = null,
    val paymentAttempted: Boolean = false,
    val completed: Transaction? = null,
    val changePending: Boolean = false,
    val cancelling: Boolean = false,
    val cancelFailure: CancelFailure? = null,
) {
    val paymentInProgress: Boolean
        get() = screen == CustomerScreen.CardPayment || screen == CustomerScreen.CashPayment || changePending

    val canCancel: Boolean
        get() = !cart.isEmpty && !cancelling && when (screen) {
            CustomerScreen.Home, CustomerScreen.ProductList, CustomerScreen.Cart, CustomerScreen.PaymentMethod -> true
            CustomerScreen.CashPayment -> cash?.settling == false
            else -> false
        }
}

class CheckoutViewModel(
    observeCatalog: ObserveCatalog,
    private val payByCard: PayByCard,
    private val payByCash: PayByCash,
    private val staffAlert: StaffAlert,
    private val printReceipt: PrintReceipt,
    private val completeScreenMillis: Long = COMPLETE_SCREEN_MILLIS,
    private val cashPollMillis: Long = CASH_POLL_MILLIS,
) : ViewModel() {
    private val _state = MutableStateFlow(CheckoutUiState())
    val state: StateFlow<CheckoutUiState> = _state.asStateFlow()
    private var completeTimer: Job? = null
    private var cashPolling: Job? = null
    private val _cancelled = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val cancelled: SharedFlow<Unit> = _cancelled

    init {
        viewModelScope.launch {
            observeCatalog().collect { catalog ->
                var abandoned = false
                _state.update { s ->
                    abandoned = false
                    if (s.screen >= CustomerScreen.CardPayment) return@update s.copy(catalog = catalog)
                    val cart = s.cart.refresh(catalog.all)
                    if (cart.isEmpty && s.screen >= CustomerScreen.Cart) {
                        abandoned = s.paymentAttempted || s.screen == CustomerScreen.PaymentMethod
                        return@update CheckoutUiState(catalog = catalog)
                    }
                    s.copy(catalog = catalog, cart = cart)
                }
                if (abandoned) payByCard.abandon()
            }
        }
    }

    fun add(product: Product) = editCart { it.add(product) }

    fun decrement(id: ProductId) = editCart { it.decrement(id) }

    fun show(screen: CustomerScreen) {
        val current = _state.value
        if (current.screen >= CustomerScreen.CardPayment || screen >= CustomerScreen.CardPayment) return
        if (screen >= CustomerScreen.Cart && current.cart.isEmpty) return
        if (current.screen == CustomerScreen.PaymentMethod && current.paymentAttempted) return
        _state.update { it.copy(screen = screen, failure = null) }
        if (screen == CustomerScreen.PaymentMethod) {
            val cart = current.cart
            viewModelScope.launch { payByCard.prepare(cart) }
        } else if (current.screen == CustomerScreen.PaymentMethod) {
            viewModelScope.launch { payByCard.abandon() }
        }
    }

    fun payByCard() {
        val cart = _state.value.cart
        if (_state.value.screen != CustomerScreen.PaymentMethod || cart.isEmpty) return
        _state.update { it.copy(screen = CustomerScreen.CardPayment, failure = null, paymentAttempted = true) }
        viewModelScope.launch {
            when (val result = payByCard(cart)) {
                is CardCheckoutResult.Paid -> complete(result.transaction)
                is CardCheckoutResult.Failed -> _state.update {
                    it.copy(screen = CustomerScreen.PaymentMethod, failure = PaymentFailure.Card)
                }
                CardCheckoutResult.Canceled -> _state.update { it.copy(screen = CustomerScreen.PaymentMethod) }
                is CardCheckoutResult.Unknown -> callStaff()
            }
        }
    }

    fun payByCash() {
        val s = _state.value
        if (s.screen != CustomerScreen.PaymentMethod || s.cart.isEmpty) return
        _state.update {
            it.copy(screen = CustomerScreen.CashPayment, failure = null, paymentAttempted = true, cash = CashState(settling = true))
        }
        viewModelScope.launch {
            payByCard.abandon()
            if (payByCash.begin()) {
                _state.update { it.copy(cash = CashState()) }
                startCashPolling()
            } else {
                _state.update { it.copy(screen = CustomerScreen.PaymentMethod, failure = PaymentFailure.CashUnavailable, cash = null) }
            }
        }
    }

    fun confirmCash() {
        val s = _state.value
        val cash = s.cash ?: return
        if (s.screen != CustomerScreen.CashPayment || cash.settling || cash.rejecting || cash.inserted < s.cart.total) return
        _state.update { it.copy(cash = cash.copy(settling = true)) }
        viewModelScope.launch {
            val result = payByCash.settle(s.cart, cash.inserted)
            cashPolling?.cancel()
            when (result) {
                is CashCheckoutResult.Paid -> {
                    complete(result.transaction, changePending = true)
                    if (payByCash.payChange(result.transaction)) changeTaken() else callStaff()
                }
                is CashCheckoutResult.NeedMore -> {
                    _state.update { it.copy(cash = CashState(inserted = result.received)) }
                    startCashPolling()
                }
                is CashCheckoutResult.NeedsStaff -> callStaff()
            }
        }
    }

    private fun startCashPolling() {
        cashPolling?.cancel()
        cashPolling = viewModelScope.launch {
            var misses = 0
            var inactive = 0
            while (true) {
                val progress = payByCash.progress()
                val settling = _state.value.cash?.settling == true
                when {
                    // While settling the server stops and ends the deposit itself; only the notice is kept up to date.
                    settling -> if (progress != null) _state.update { s ->
                        s.copy(cash = s.cash?.copy(rejecting = progress.rejecting))
                    }
                    progress == null -> if (++misses >= MAX_POLL_MISSES) return@launch callStaff()
                    !progress.active -> if (++inactive >= MAX_INACTIVE_POLLS) return@launch depositLost()
                    progress.fault != null -> return@launch callStaff()
                    else -> {
                        misses = 0
                        inactive = 0
                        _state.update { s ->
                            val cash = s.cash ?: return@update s
                            s.copy(cash = cash.copy(inserted = progress.inserted, rejecting = progress.rejecting))
                        }
                    }
                }
                delay(cashPollMillis)
            }
        }
    }

    private fun depositLost() {
        val s = _state.value
        callStaff()
        val inserted = s.cash?.inserted ?: Yen(0)
        if (inserted > Yen(0)) viewModelScope.launch { payByCash.lost(s.cart, inserted) }
    }

    private fun callStaff() {
        cashPolling?.cancel()
        _state.update { it.copy(screen = CustomerScreen.StaffCall, changePending = false) }
        staffAlert.ring()
    }

    fun dismissComplete() {
        if (!_state.value.changePending) finish()
    }

    fun finish() {
        completeTimer?.cancel()
        cashPolling?.cancel()
        _state.update { CheckoutUiState(catalog = it.catalog) }
    }

    fun staffClosed() {
        if (_state.value.screen == CustomerScreen.StaffCall) finish()
        _state.update { it.copy(cancelFailure = null) }
    }

    fun cancelCheckout() {
        val s = _state.value
        if (!s.canCancel) return
        if (s.screen != CustomerScreen.CashPayment) {
            finish()
            viewModelScope.launch { payByCard.abandon() }
            _cancelled.tryEmit(Unit)
            return
        }
        cashPolling?.cancel()
        _state.update { it.copy(cancelling = true, cash = it.cash?.copy(settling = true)) }
        viewModelScope.launch {
            when (val result = payByCash.cancel(s.cart, s.cash?.inserted ?: Yen(0))) {
                CashCancelResult.Returned -> {
                    finish()
                    _cancelled.tryEmit(Unit)
                }
                is CashCancelResult.NeedsStaff -> {
                    finish()
                    _state.update { it.copy(cancelFailure = CancelFailure(result.received, result.returned)) }
                }
            }
        }
    }

    private fun complete(transaction: Transaction, changePending: Boolean = false) {
        viewModelScope.launch { if (!printReceipt(transaction)) staffAlert.ring() }
        _state.update { it.copy(screen = CustomerScreen.Complete, completed = transaction, changePending = changePending) }
        if (!changePending) leaveCompleteLater()
    }

    private fun changeTaken() {
        _state.update { it.copy(changePending = false) }
        leaveCompleteLater()
    }

    private fun leaveCompleteLater() {
        completeTimer = viewModelScope.launch {
            delay(completeScreenMillis)
            finish()
        }
    }

    private fun editCart(change: (Cart) -> Cart) = _state.update { s ->
        if (s.screen >= CustomerScreen.PaymentMethod) return@update s
        val cart = change(s.cart)
        s.copy(cart = cart, screen = if (cart.isEmpty && s.screen == CustomerScreen.Cart) CustomerScreen.Home else s.screen)
    }

    private companion object {
        const val COMPLETE_SCREEN_MILLIS = 5_000L
        const val CASH_POLL_MILLIS = 500L
        const val MAX_POLL_MISSES = 20
        const val MAX_INACTIVE_POLLS = 3
    }
}
