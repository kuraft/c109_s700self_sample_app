package com.kuraft.s700self.app.ui.staff

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kuraft.s700self.domain.connection.ChooseServer
import com.kuraft.s700self.domain.connection.FoundPrinter
import com.kuraft.s700self.domain.connection.FoundServer
import com.kuraft.s700self.domain.connection.PaperWidth
import com.kuraft.s700self.domain.connection.PrinterSettings
import com.kuraft.s700self.domain.connection.PrinterSetup
import com.kuraft.s700self.domain.connection.ServerAddress
import com.kuraft.s700self.domain.connection.ServerAddressRepository
import com.kuraft.s700self.domain.connection.ServerFinder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ConnectionsUiState(
    val foundServers: List<FoundServer> = emptyList(),
    val serverSearchFailed: Boolean = false,
    val printer: String? = null,
    val paperWidth: PaperWidth? = null,
    val foundPrinters: List<FoundPrinter> = emptyList(),
    val printerSearching: Boolean = false,
    val printerSearchFailed: Boolean = false,
    val printerBusy: Boolean = false,
    val printerFailed: Boolean = false,
)

class ConnectionsViewModel(
    private val addresses: ServerAddressRepository,
    private val finder: ServerFinder,
    private val chooseServer: ChooseServer,
    private val printers: PrinterSetup,
) : ViewModel() {
    val server: StateFlow<ServerAddress?> = addresses.observe()
    private val _state = MutableStateFlow(ConnectionsUiState())
    val state: StateFlow<ConnectionsUiState> = _state.asStateFlow()
    private var finding: Job? = null
    private var printerJob: Job? = null
    private var printerSearch: Job? = null
    private var opened = false

    fun open() {
        opened = true
        finding?.cancel()
        _state.value = ConnectionsUiState()
        finding = viewModelScope.launch {
            finder.find()
                .catch { _state.update { it.copy(serverSearchFailed = true) } }
                .collect { found -> _state.update { it.copy(foundServers = found) } }
        }
        loadPrinter()
        findPrinters()
    }

    fun leave() {
        opened = false
        finding?.cancel()
        finding = null
        printerJob?.cancel()
        printerSearch?.cancel()
        _state.value = ConnectionsUiState()
    }

    fun selectServer(found: FoundServer) {
        viewModelScope.launch {
            chooseServer.select(found)
            if (!opened) return@launch
            loadPrinter()
            findPrinters()
        }
    }

    fun enterServer(host: String, port: String, onDone: (Boolean) -> Unit) {
        viewModelScope.launch {
            val ok = chooseServer.enter(host, port.toIntOrNull() ?: 0)
            if (ok && opened) {
                loadPrinter()
                findPrinters()
            }
            onDone(ok)
        }
    }

    fun findPrinters() {
        printerSearch?.cancel()
        _state.update { it.copy(foundPrinters = emptyList(), printerSearching = true, printerSearchFailed = false) }
        printerSearch = viewModelScope.launch {
            val found = try {
                printers.find()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            _state.update {
                it.copy(foundPrinters = found.orEmpty(), printerSearching = false, printerSearchFailed = found == null)
            }
        }
    }

    fun selectPrinter(address: String) = printerTask {
        printers.select(address)
        show(printers.settings())
    }

    fun selectPaperWidth(width: PaperWidth) = printerTask {
        printers.selectPaperWidth(width)
        show(printers.settings())
    }

    private fun loadPrinter() = printerTask(force = true) {
        _state.update { it.copy(printer = null, paperWidth = null) }
        show(printers.settings())
    }

    private fun show(settings: PrinterSettings) {
        _state.update { it.copy(printer = settings.address, paperWidth = settings.paperWidth) }
    }

    private fun printerTask(force: Boolean = false, block: suspend () -> Unit) {
        if (!force && _state.value.printerBusy) return
        printerJob?.cancel()
        _state.update { it.copy(printerBusy = true, printerFailed = false) }
        printerJob = viewModelScope.launch {
            val failed = try {
                block()
                false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                true
            }
            _state.update { it.copy(printerBusy = false, printerFailed = failed) }
        }
    }
}
