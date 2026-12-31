package com.kuraft.s700self.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.kuraft.s700self.app.AppContainer
import com.kuraft.s700self.app.ui.customer.CheckoutViewModel
import com.kuraft.s700self.app.ui.staff.CashBoxViewModel
import com.kuraft.s700self.app.ui.staff.ConnectionsViewModel
import com.kuraft.s700self.app.ui.staff.ReportsViewModel
import com.kuraft.s700self.app.ui.staff.StaffViewModel
import com.kuraft.s700self.domain.reader.CardReader
import com.kuraft.s700self.domain.reader.ConnectCardReader
import com.kuraft.s700self.domain.reader.ReaderState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.time.Clock

class MainViewModel(
    private val cardReader: CardReader,
    private val connectCardReader: ConnectCardReader,
) : ViewModel() {
    init {
        viewModelScope.launch {
            cardReader.state.collectLatest { state ->
                when (state) {
                    ReaderState.Disconnected -> connectCardReader()
                    is ReaderState.Failed -> {
                        delay(RETRY_DELAY_MS)
                        connectCardReader()
                    }
                    else -> Unit
                }
            }
        }
    }

    fun connect() {
        viewModelScope.launch { connectCardReader() }
    }

    companion object {
        private const val RETRY_DELAY_MS = 5_000L

        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer { MainViewModel(container.cardReader, container.connectCardReader) }
            initializer { CheckoutViewModel(container.observeCatalog, container.payByCard, container.payByCash, container.staffAlert, container.printReceipt) }
            initializer { CashBoxViewModel(container.manageCashBox) }
            initializer { ReportsViewModel(container.summarizeSales, container.backupData, Clock.systemDefaultZone()) }
            initializer {
                ConnectionsViewModel(container.serverAddress, container.serverFinder, container.chooseServer, container.printerSetup)
            }
            initializer {
                StaffViewModel(
                    container.staffPin,
                    container.settings,
                    container.observeCatalog,
                    container.manageProducts,
                    container.transactions,
                    container.refundSale,
                    container.printReceipt,
                )
            }
        }
    }
}
