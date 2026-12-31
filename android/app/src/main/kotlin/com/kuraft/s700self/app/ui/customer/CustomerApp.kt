package com.kuraft.s700self.app.ui.customer

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kuraft.s700self.app.ui.staffEntry
import com.kuraft.s700self.app.ui.theme.PosHeader

@Composable
fun CustomerApp(storeName: String, viewModel: CheckoutViewModel, onStaffEntry: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Surface {
        Column {
            PosHeader(
                storeName,
                Modifier.staffEntry(onStaffEntry),
            )
            Box(Modifier.weight(1f).fillMaxWidth()) {
                CustomerScreenContent(state, viewModel, onStaffEntry)
            }
        }
    }
}

@Composable
private fun CustomerScreenContent(state: CheckoutUiState, viewModel: CheckoutViewModel, onStaffEntry: () -> Unit) {
    when (state.screen) {
        CustomerScreen.Home -> HomeScreen(
            catalog = state.catalog,
            cart = state.cart,
            onAdd = viewModel::add,
            onShowAll = { viewModel.show(CustomerScreen.ProductList) },
            onCheckout = { viewModel.show(CustomerScreen.Cart) },
        )
        CustomerScreen.ProductList -> ProductListScreen(
            products = state.catalog.all,
            cart = state.cart,
            onAdd = viewModel::add,
            onBack = { viewModel.show(CustomerScreen.Home) },
            onCheckout = { viewModel.show(CustomerScreen.Cart) },
        )
        CustomerScreen.Cart -> CartScreen(
            cart = state.cart,
            onIncrement = viewModel::add,
            onDecrement = viewModel::decrement,
            onBack = { viewModel.show(CustomerScreen.Home) },
            onPay = { viewModel.show(CustomerScreen.PaymentMethod) },
        )
        CustomerScreen.PaymentMethod -> PaymentMethodScreen(
            total = state.cart.total,
            failure = state.failure,
            canGoBack = !state.paymentAttempted,
            onBack = { viewModel.show(CustomerScreen.Cart) },
            onCard = viewModel::payByCard,
            onCash = viewModel::payByCash,
        )
        CustomerScreen.CardPayment -> ProcessingScreen()
        CustomerScreen.CashPayment -> {
            val cash = state.cash ?: CashState(settling = true)
            CashPaymentScreen(
                total = state.cart.total,
                inserted = cash.inserted,
                canConfirm = !cash.settling && !cash.rejecting,
                rejecting = cash.rejecting,
                onConfirm = viewModel::confirmCash,
            )
        }
        CustomerScreen.StaffCall -> StaffCallScreen(onStaffEntry = onStaffEntry)
        CustomerScreen.Complete -> CompleteScreen(onDone = viewModel::dismissComplete)
    }
}
