package com.kuraft.s700self.app.ui.staff

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kuraft.s700self.app.R
import com.kuraft.s700self.app.ui.customer.BackButton
import com.kuraft.s700self.app.ui.customer.CancelFailure
import com.kuraft.s700self.app.ui.display
import com.kuraft.s700self.app.ui.theme.Notice
import com.kuraft.s700self.app.ui.theme.PosColors
import com.kuraft.s700self.app.ui.theme.PosButton
import com.kuraft.s700self.app.ui.theme.PosButtonKind
import com.kuraft.s700self.app.ui.theme.PosHeader

@Composable
fun StaffApp(
    viewModel: StaffViewModel,
    cashBox: CashBoxViewModel,
    reports: ReportsViewModel,
    connections: ConnectionsViewModel,
    paymentInProgress: Boolean = false,
    checkoutCancel: CheckoutCancelUi = CheckoutCancelUi(),
    onCancelCheckout: () -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val catalog by viewModel.catalog.collectAsStateWithLifecycle()
    val cash by cashBox.state.collectAsStateWithLifecycle()
    val report by reports.state.collectAsStateWithLifecycle()
    val backToCashMachine = {
        cashBox.leave()
        viewModel.back()
    }
    BackHandler {
        if (checkoutCancel.cancelling) return@BackHandler
        val cashTask = state.screen in CASH_TASK_SCREENS
        when {
            state.screen == StaffScreen.Backup -> if (!report.busy) {
                reports.clearBackupResult()
                viewModel.back()
            }
            !cashTask || cash.canLeave -> backToCashMachine()
        }
    }
    Surface {
        when (val screen = state.screen) {
            StaffScreen.Pin -> PinScreen(state.pinError, viewModel::submitPin, viewModel::close)
            StaffScreen.Menu -> StaffMenuScreen(paymentInProgress, checkoutCancel, onCancelCheckout, viewModel::show) {
                if (!checkoutCancel.cancelling) viewModel.close()
            }
            StaffScreen.Sales -> SalesScreen(report, reports::load, viewModel::back)
            StaffScreen.Backup -> BackupScreen(report, reports::run) {
                reports.clearBackupResult()
                viewModel.back()
            }
            StaffScreen.CashMachine -> CashMachineScreen(
                cash,
                cashBox::refresh,
                cashBox::reset,
                cashBox::takeControl,
                {
                    cashBox.clearResult()
                    viewModel.show(it)
                },
                viewModel::back,
            )
            StaffScreen.CashSupply -> CashCountingScreen(
                stringResource(R.string.cash_supply), cash, cashBox::startSupply, cashBox::finishSupply, backToCashMachine,
            )
            StaffScreen.CashDeposit -> CashCountingScreen(
                stringResource(R.string.kind_deposit), cash, cashBox::startDeposit, cashBox::commitDeposit, backToCashMachine,
            )
            StaffScreen.CashCollect -> CashCollectScreen(cash, cashBox::collect, backToCashMachine)
            StaffScreen.CashWithdraw -> CashWithdrawScreen(cash, cashBox::withdraw, backToCashMachine)
            StaffScreen.History -> {
                val history by viewModel.history.collectAsStateWithLifecycle()
                HistoryScreen(history, { viewModel.show(StaffScreen.Detail(it)) }, viewModel::back)
            }
            is StaffScreen.Detail -> TransactionDetailScreen(
                transaction = screen.transaction,
                canRefund = !paymentInProgress && viewModel.canRefund(screen.transaction),
                refunding = state.refunding,
                refundResult = state.refundResult,
                onRefund = { viewModel.refund(screen.transaction) },
                canReprint = viewModel.canReprint(screen.transaction),
                reprintResult = state.reprintResult,
                onReprint = { viewModel.reprint(screen.transaction) },
                onBack = viewModel::back,
            )
            StaffScreen.Products -> ProductsScreen(catalog.all, { viewModel.show(StaffScreen.ProductEdit(it)) }, viewModel::back)
            is StaffScreen.ProductEdit -> ProductEditScreen(
                product = screen.id?.let { id -> catalog.all.firstOrNull { it.id == id } },
                onSave = viewModel::saveProduct,
                onDelete = viewModel::deleteProduct,
                onBack = viewModel::back,
            )
            StaffScreen.Placement -> PlacementScreen(catalog.all, viewModel::arrange, viewModel::back)
            StaffScreen.Connections -> {
                val server by connections.server.collectAsStateWithLifecycle()
                val connectionState by connections.state.collectAsStateWithLifecycle()
                DisposableEffect(Unit) {
                    connections.open()
                    onDispose { connections.leave() }
                }
                ConnectionsScreen(
                    server = server,
                    state = connectionState,
                    onSelectServer = connections::selectServer,
                    onEnterServer = connections::enterServer,
                    onFindPrinters = connections::findPrinters,
                    onSelectPrinter = connections::selectPrinter,
                    onSelectPaperWidth = connections::selectPaperWidth,
                    onBack = viewModel::back,
                )
            }
            StaffScreen.Store -> {
                val settings by viewModel.settings.collectAsStateWithLifecycle()
                StoreScreen(
                    storeName = settings?.storeName.orEmpty(),
                    registrationNumber = settings?.registrationNumber.orEmpty(),
                    onSaveStore = viewModel::saveStore,
                    onChangePin = viewModel::changePin,
                    onBack = viewModel::back,
                )
            }
        }
    }
}

data class CheckoutCancelUi(
    val available: Boolean = false,
    val cancelling: Boolean = false,
    val failure: CancelFailure? = null,
)

@Composable
private fun StaffMenuScreen(
    paymentInProgress: Boolean,
    checkoutCancel: CheckoutCancelUi,
    onCancelCheckout: () -> Unit,
    onShow: (StaffScreen) -> Unit,
    onClose: () -> Unit,
) {
    var confirmCancel by remember { mutableStateOf(false) }
    StaffPage(stringResource(R.string.staff_menu), onClose, backLabel = stringResource(R.string.close)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            checkoutCancel.failure?.let { CancelFailureNotice(it) }
            if (checkoutCancel.available || checkoutCancel.cancelling) {
                PosButton(
                    stringResource(if (checkoutCancel.cancelling) R.string.cancelling_checkout else R.string.cancel_checkout),
                    { confirmCancel = true },
                    Modifier.fillMaxWidth().height(64.dp),
                    kind = PosButtonKind.Cancel,
                    enabled = checkoutCancel.available,
                )
            }
            listOf(
                R.string.history to StaffScreen.History,
                R.string.products to StaffScreen.Products,
                R.string.placement to StaffScreen.Placement,
                R.string.cash_machine to StaffScreen.CashMachine,
                R.string.sales to StaffScreen.Sales,
                R.string.backup to StaffScreen.Backup,
                R.string.connections to StaffScreen.Connections,
                R.string.store_and_pin to StaffScreen.Store,
            ).forEach { (label, screen) ->
                PosButton(
                    stringResource(label),
                    { onShow(screen) },
                    Modifier.fillMaxWidth().height(64.dp),
                    kind = PosButtonKind.Normal,
                    enabled = !checkoutCancel.cancelling && (!paymentInProgress || screen !in BLOCKED_DURING_PAYMENT),
                )
            }
        }
    }
    if (confirmCancel) {
        ConfirmDialog(
            text = stringResource(R.string.confirm_cancel_checkout),
            onConfirm = {
                confirmCancel = false
                onCancelCheckout()
            },
            onDismiss = { confirmCancel = false },
        )
    }
}

@Composable
private fun CancelFailureNotice(failure: CancelFailure) {
    val text = if (failure.received.amount > 0) {
        stringResource(R.string.cancel_return_short, failure.received.display(), failure.returned.display())
    } else {
        stringResource(R.string.cancel_return_failed)
    }
    Notice(text, PosColors.DestructiveSubtle, PosColors.DestructiveOnSubtle)
}

@Composable
fun StaffPage(
    title: String,
    onBack: () -> Unit,
    backLabel: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        PosHeader(title) {
            BackButton(onBack, label = backLabel)
        }
        Column(
            modifier = Modifier.weight(1f).fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

private val CASH_TASK_SCREENS = setOf(
    StaffScreen.CashSupply,
    StaffScreen.CashDeposit,
    StaffScreen.CashCollect,
    StaffScreen.CashWithdraw,
)

private val BLOCKED_DURING_PAYMENT = setOf<StaffScreen>(StaffScreen.CashMachine, StaffScreen.Connections)
