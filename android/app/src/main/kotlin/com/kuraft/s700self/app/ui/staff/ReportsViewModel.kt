package com.kuraft.s700self.app.ui.staff

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kuraft.s700self.domain.backup.BackupData
import com.kuraft.s700self.domain.sales.SalesSummary
import com.kuraft.s700self.domain.sales.SummarizeSales
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate

enum class Period { TODAY, MONTH }

enum class BackupAction { EXPORT_PRODUCTS, IMPORT_PRODUCTS, EXPORT_TRANSACTIONS }

data class BackupResult(val action: BackupAction, val count: Int?)

data class ReportsUiState(
    val period: Period = Period.TODAY,
    val summary: SalesSummary? = null,
    val busy: Boolean = false,
    val backupResult: BackupResult? = null,
)

class ReportsViewModel(
    private val summarize: SummarizeSales,
    private val backup: BackupData,
    private val clock: Clock,
) : ViewModel() {
    private val _state = MutableStateFlow(ReportsUiState())
    val state: StateFlow<ReportsUiState> = _state.asStateFlow()

    fun load(period: Period = _state.value.period) {
        _state.update { it.copy(period = period, summary = null) }
        viewModelScope.launch {
            val today = LocalDate.now(clock)
            val from = if (period == Period.TODAY) today else today.withDayOfMonth(1)
            val until = if (period == Period.TODAY) today.plusDays(1) else from.plusMonths(1)
            val zone = clock.zone
            val summary = try {
                summarize(from.atStartOfDay(zone).toInstant(), until.atStartOfDay(zone).toInstant())
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return@launch
            }
            _state.update { if (it.period == period) it.copy(summary = summary) else it }
        }
    }

    fun run(action: BackupAction) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, backupResult = null) }
        viewModelScope.launch {
            val count = try {
                when (action) {
                    BackupAction.EXPORT_PRODUCTS -> backup.exportProducts()
                    BackupAction.IMPORT_PRODUCTS -> backup.importProducts()
                    BackupAction.EXPORT_TRANSACTIONS -> backup.exportTransactions()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            _state.update { it.copy(busy = false, backupResult = BackupResult(action, count)) }
        }
    }

    fun clearBackupResult() = _state.update { it.copy(backupResult = null) }
}
