package com.kuraft.s700self.app.ui.staff

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kuraft.s700self.domain.cashbox.CashInventory
import com.kuraft.s700self.domain.cashbox.CollectTarget
import com.kuraft.s700self.domain.cashbox.ManageCashBox
import com.kuraft.s700self.domain.cashbox.ResetResult
import com.kuraft.s700self.domain.money.Yen
import com.kuraft.s700self.domain.transaction.TransactionStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface CashResult {
    data class Supplied(val amount: Yen) : CashResult
    data class Collected(val amount: Yen, val ok: Boolean) : CashResult
    data class Deposited(val amount: Yen) : CashResult
    data class Withdrew(val amount: Yen, val ok: Boolean) : CashResult
    data class Reset(val result: ResetResult) : CashResult
    data object Failed : CashResult
}

data class CashBoxUiState(
    val inventory: CashInventory? = null,
    val controlLost: Boolean = false,
    val unavailable: Boolean = false,
    val busy: Boolean = false,
    val counting: Yen? = null,
    val result: CashResult? = null,
) {
    /** A counting task can be abandoned when it never started or when finishing it failed. */
    val canLeave: Boolean get() = !busy && (counting == null || result == CashResult.Failed)
}

class CashBoxViewModel(
    private val manage: ManageCashBox,
    private val pollMillis: Long = POLL_MILLIS,
) : ViewModel() {
    private val _state = MutableStateFlow(CashBoxUiState())
    val state: StateFlow<CashBoxUiState> = _state.asStateFlow()
    private var polling: Job? = null

    fun refresh() = run(clearResult = false) {
        val status = manage.status()
        _state.update { it.copy(inventory = status.inventory, controlLost = status.controlLost, unavailable = false, result = null) }
    }

    fun takeControl() = run {
        manage.takeControl()
        val status = runCatching { manage.status() }.getOrNull()
        _state.update {
            it.copy(
                inventory = status?.inventory ?: it.inventory,
                controlLost = status?.controlLost ?: false,
                unavailable = false,
            )
        }
    }

    fun startSupply() = startCounting(manage::beginSupply) { manage.supplyCounts().total }

    fun finishSupply() = finishCounting { CashResult.Supplied(manage.endSupply().total) }

    fun startDeposit() = startCounting(manage::beginDeposit) { manage.depositProgress().inserted }

    fun commitDeposit() = finishCounting { CashResult.Deposited(manage.commitDeposit().total) }

    fun collect(target: CollectTarget) = run {
        val d = manage.collect(target)
        _state.update { it.copy(result = CashResult.Collected(d.amount, d.ok)) }
    }

    fun withdraw(amount: Yen) = run {
        val t = manage.withdraw(amount)
        _state.update { it.copy(result = CashResult.Withdrew(t.total, t.status == TransactionStatus.COMPLETED)) }
    }

    fun reset() = run {
        val result = manage.reset()
        val status = runCatching { manage.status() }.getOrNull()
        _state.update {
            it.copy(
                inventory = status?.inventory ?: it.inventory,
                controlLost = status?.controlLost ?: it.controlLost,
                result = CashResult.Reset(result),
            )
        }
    }

    fun clearResult() = _state.update { it.copy(result = null) }

    fun leave() {
        if (!_state.value.canLeave) return
        polling?.cancel()
        polling = null
        _state.update { it.copy(counting = null, result = null) }
    }

    private fun startCounting(begin: suspend () -> Unit, read: suspend () -> Yen) {
        if (_state.value.busy || _state.value.counting != null) return
        run {
            begin()
            _state.update { it.copy(counting = Yen(0)) }
            polling = viewModelScope.launch {
                while (true) {
                    runCatching { read() }.onSuccess { amount ->
                        _state.update { s -> if (s.counting == null) s else s.copy(counting = amount) }
                    }
                    delay(pollMillis)
                }
            }
        }
    }

    private fun finishCounting(finish: suspend () -> CashResult) {
        if (_state.value.counting == null) return
        polling?.cancel()
        run {
            val result = finish()
            _state.update { it.copy(counting = null, result = result) }
        }
    }

    private fun run(clearResult: Boolean = true, block: suspend () -> Unit) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, result = if (clearResult) null else it.result) }
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _state.update { it.copy(result = CashResult.Failed, unavailable = it.inventory == null) }
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
    }

    private companion object {
        const val POLL_MILLIS = 1_000L
    }
}
