package com.kuraft.s700self.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kuraft.s700self.app.ui.MainViewModel
import com.kuraft.s700self.app.ui.customer.CheckoutViewModel
import com.kuraft.s700self.app.ui.customer.CustomerApp
import com.kuraft.s700self.app.ui.staff.CashBoxViewModel
import com.kuraft.s700self.app.ui.staff.CheckoutCancelUi
import com.kuraft.s700self.app.ui.staff.ConnectionsViewModel
import com.kuraft.s700self.app.ui.staff.ReportsViewModel
import com.kuraft.s700self.app.ui.staff.StaffApp
import com.kuraft.s700self.app.ui.staff.StaffViewModel
import com.kuraft.s700self.app.ui.theme.S700SelfTheme

class MainActivity : ComponentActivity() {
    private val factory by lazy { MainViewModel.factory((application as S700SelfApplication).container) }
    private val mainViewModel: MainViewModel by viewModels { factory }
    private val checkoutViewModel: CheckoutViewModel by viewModels { factory }
    private val staffViewModel: StaffViewModel by viewModels { factory }
    private val cashBoxViewModel: CashBoxViewModel by viewModels { factory }
    private val reportsViewModel: ReportsViewModel by viewModels { factory }
    private val connectionsViewModel: ConnectionsViewModel by viewModels { factory }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        mainViewModel
        setContent {
            S700SelfTheme {
                val staff by staffViewModel.state.collectAsStateWithLifecycle()
                val settings by staffViewModel.settings.collectAsStateWithLifecycle()
                val checkout by checkoutViewModel.state.collectAsStateWithLifecycle()
                if (staff.open) {
                    StaffApp(
                        staffViewModel,
                        cashBoxViewModel,
                        reportsViewModel,
                        connectionsViewModel,
                        paymentInProgress = checkout.paymentInProgress,
                        checkoutCancel = CheckoutCancelUi(checkout.canCancel, checkout.cancelling, checkout.cancelFailure),
                        onCancelCheckout = checkoutViewModel::cancelCheckout,
                    )
                } else {
                    CustomerApp(settings?.storeName.orEmpty(), checkoutViewModel, onStaffEntry = staffViewModel::open)
                }
                LaunchedEffect(Unit) {
                    staffViewModel.sessionEnded.collect { checkoutViewModel.staffClosed() }
                }
                LaunchedEffect(Unit) {
                    checkoutViewModel.cancelled.collect { staffViewModel.close() }
                }
            }
        }
    }
}
