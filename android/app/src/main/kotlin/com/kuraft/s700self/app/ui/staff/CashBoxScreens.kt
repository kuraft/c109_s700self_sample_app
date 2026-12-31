package com.kuraft.s700self.app.ui.staff

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.kuraft.s700self.app.R
import com.kuraft.s700self.app.ui.display
import com.kuraft.s700self.app.ui.theme.Notice
import com.kuraft.s700self.app.ui.theme.PosButton
import com.kuraft.s700self.app.ui.theme.PosButtonKind
import com.kuraft.s700self.app.ui.theme.PosColors
import com.kuraft.s700self.domain.cashbox.CollectTarget
import com.kuraft.s700self.domain.cashbox.ResetResult
import com.kuraft.s700self.domain.money.Yen

@Composable
fun CashMachineScreen(
    state: CashBoxUiState,
    onRefresh: () -> Unit,
    onReset: () -> Unit,
    onTakeControl: () -> Unit,
    onShow: (StaffScreen) -> Unit,
    onBack: () -> Unit,
) {
    LaunchedEffect(Unit) { onRefresh() }
    var confirmReset by remember { mutableStateOf(false) }
    var confirmTakeControl by remember { mutableStateOf(false) }
    val usable = !state.busy && !state.controlLost
    StaffPage(stringResource(R.string.cash_machine), onBack) {
        if (state.controlLost) {
            Notice(stringResource(R.string.cash_control_lost), PosColors.WarningSubtle, PosColors.WarningOnSubtle)
            PosButton(
                onClick = { confirmTakeControl = true },
                enabled = !state.busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
            ) {
                Text(stringResource(R.string.cash_take_control))
            }
        }
        val inventory = state.inventory
        when {
            inventory != null -> {
                Row(Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.cash_on_hand), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Text(inventory.total.display(), style = MaterialTheme.typography.titleMedium)
                }
                LazyColumn(Modifier.weight(1f)) {
                    items(inventory.counts.entries.sortedByDescending { it.key }, key = { it.key }) { (denom, count) ->
                        Row(Modifier.fillMaxWidth()) {
                            Text(Yen(denom.toLong()).display(), Modifier.weight(1f))
                            Text(stringResource(R.string.pieces, count))
                        }
                        HorizontalDivider()
                    }
                }
            }
            state.unavailable -> Text(stringResource(R.string.cash_machine_unavailable), color = MaterialTheme.colorScheme.error)
        }
        if (inventory != null || state.result is CashResult.Reset) ResultText(state.result)
        listOf(
            R.string.cash_supply to StaffScreen.CashSupply,
            R.string.cash_collect to StaffScreen.CashCollect,
            R.string.kind_deposit to StaffScreen.CashDeposit,
            R.string.kind_withdrawal to StaffScreen.CashWithdraw,
        ).chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { (label, screen) ->
                    PosButton(
                        onClick = { onShow(screen) },
                        enabled = usable,
                        modifier = Modifier.weight(1f).heightIn(min = 64.dp),
                    ) {
                        Text(stringResource(label))
                    }
                }
            }
        }
        PosButton(
            onClick = { confirmReset = true },
            enabled = usable,
            modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
            kind = PosButtonKind.Cancel,
        ) {
            Text(stringResource(R.string.cash_reset))
        }
    }
    if (confirmReset) {
        ConfirmDialog(
            text = stringResource(R.string.confirm_cash_reset),
            onConfirm = {
                confirmReset = false
                onReset()
            },
            onDismiss = { confirmReset = false },
        )
    }
    if (confirmTakeControl) {
        ConfirmDialog(
            text = stringResource(R.string.confirm_take_control),
            onConfirm = {
                confirmTakeControl = false
                onTakeControl()
            },
            onDismiss = { confirmTakeControl = false },
        )
    }
}

@Composable
fun CashCountingScreen(
    title: String,
    state: CashBoxUiState,
    onStart: () -> Unit,
    onFinish: () -> Unit,
    onBack: () -> Unit,
) {
    LaunchedEffect(Unit) { if (state.result == null) onStart() }
    val counting = state.counting
    StaffPage(title, onBack = { if (state.canLeave) onBack() }) {
        if (counting != null) {
            Text(stringResource(R.string.counted), style = MaterialTheme.typography.titleLarge)
            Text(
                counting.display(),
                style = MaterialTheme.typography.displayMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            PosButton(onClick = onFinish, enabled = !state.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp)) {
                Text(stringResource(R.string.confirm))
            }
        }
        ResultText(state.result)
    }
}

@Composable
fun CashCollectScreen(state: CashBoxUiState, onCollect: (CollectTarget) -> Unit, onBack: () -> Unit) {
    var confirm by remember { mutableStateOf<CollectTarget?>(null) }
    StaffPage(stringResource(R.string.cash_collect), onBack = { if (!state.busy) onBack() }) {
        listOf(CollectTarget.REMAINDER to R.string.collect_remainder, CollectTarget.ALL to R.string.collect_all).forEach { (target, label) ->
            PosButton(
                onClick = { confirm = target },
                enabled = !state.busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
                kind = PosButtonKind.Normal,
            ) {
                Text(stringResource(label))
            }
        }
        ResultText(state.result)
    }
    confirm?.let { target ->
        ConfirmDialog(
            text = stringResource(if (target == CollectTarget.ALL) R.string.collect_all else R.string.collect_remainder),
            onConfirm = {
                confirm = null
                onCollect(target)
            },
            onDismiss = { confirm = null },
        )
    }
}

@Composable
fun CashWithdrawScreen(state: CashBoxUiState, onWithdraw: (Yen) -> Unit, onBack: () -> Unit) {
    var digits by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf(false) }
    val amount = digits.toLongOrNull()?.takeIf { it > 0 }?.let(::Yen)
    StaffPage(stringResource(R.string.kind_withdrawal), onBack = { if (!state.busy) onBack() }) {
        Text(
            (amount ?: Yen(0)).display(),
            style = MaterialTheme.typography.displaySmall,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("C", "0", "00")).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { key ->
                    PosButton(
                        kind = if (key == "C") PosButtonKind.Cancel else PosButtonKind.Key,
                        onClick = { digits = if (key == "C") "" else (digits + key).trimStart('0').take(7) },
                        modifier = Modifier.weight(1f).heightIn(min = 56.dp),
                    ) { Text(key, style = MaterialTheme.typography.titleLarge) }
                }
            }
        }
        PosButton(
            onClick = { confirm = true },
            enabled = amount != null && !state.busy,
            modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
        ) { Text(stringResource(R.string.kind_withdrawal)) }
        ResultText(state.result)
    }
    if (confirm && amount != null) {
        ConfirmDialog(
            text = stringResource(R.string.confirm_withdraw, amount.display()),
            onConfirm = {
                confirm = false
                digits = ""
                onWithdraw(amount)
            },
            onDismiss = { confirm = false },
        )
    }
}

@Composable
internal fun ConfirmDialog(text: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.confirm)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun ResultText(result: CashResult?) {
    val (text, ok) = when (result) {
        null -> return
        is CashResult.Supplied -> stringResource(R.string.result_supplied, result.amount.display()) to true
        is CashResult.Deposited -> stringResource(R.string.result_deposited, result.amount.display()) to true
        is CashResult.Collected -> stringResource(R.string.result_collected, result.amount.display()) to result.ok
        is CashResult.Withdrew -> stringResource(R.string.result_withdrew, result.amount.display()) to result.ok
        is CashResult.Reset -> resetText(result.result)
        CashResult.Failed -> stringResource(R.string.cash_machine_unavailable) to false
    }
    val needsCheck = !ok && (result as? CashResult.Reset)?.result != ResetResult.DepositSessionStuck
    Text(
        if (needsCheck) "$text ${stringResource(R.string.check_cash_machine)}" else text,
        style = MaterialTheme.typography.titleMedium,
        color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
    )
}

@Composable
private fun resetText(result: ResetResult): Pair<String, Boolean> = when (result) {
    is ResetResult.DepositReturned -> when {
        result.received.amount == 0L -> stringResource(R.string.result_reset) to true
        result.returned >= result.received -> stringResource(R.string.result_reset_returned, result.received.display()) to true
        else -> stringResource(R.string.result_reset_return_short, result.received.display(), result.returned.display()) to false
    }
    is ResetResult.SupplyEnded -> stringResource(R.string.result_supplied, result.supplied.display()) to true
    ResetResult.MachineReset -> stringResource(R.string.result_reset) to true
    ResetResult.AlreadyIdle -> stringResource(R.string.result_reset_idle) to true
    is ResetResult.DepositFailed -> if (result.received.amount > 0 && result.stage in setOf("end", "dispense")) {
        stringResource(R.string.result_reset_return_short, result.received.display(), result.returned.display()) to false
    } else {
        stringResource(R.string.result_reset_failed) to false
    }
    ResetResult.DepositSessionStuck -> stringResource(R.string.result_reset_stuck) to false
}
