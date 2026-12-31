package com.kuraft.s700self.app.ui.staff

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.unit.dp
import com.kuraft.s700self.app.R
import com.kuraft.s700self.app.ui.display
import com.kuraft.s700self.app.ui.theme.PosButton
import com.kuraft.s700self.app.ui.theme.PosButtonKind
import com.kuraft.s700self.domain.sales.Tally

@Composable
fun SalesScreen(state: ReportsUiState, onLoad: (Period) -> Unit, onBack: () -> Unit) {
    LaunchedEffect(Unit) { onLoad(state.period) }
    StaffPage(stringResource(R.string.sales), onBack) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Period.entries.forEach { p ->
                FilterChip(
                    selected = state.period == p,
                    onClick = { onLoad(p) },
                    label = { Text(stringResource(if (p == Period.TODAY) R.string.today else R.string.this_month)) },
                )
            }
        }
        val s = state.summary ?: return@StaffPage
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TallyRow(stringResource(R.string.sales_total), s.total, MaterialTheme.typography.titleLarge)
            HorizontalDivider()
            TallyRow(stringResource(R.string.pay_by_card), s.card)
            s.cardByBrand.forEach { (brand, t) -> TallyRow("  ${brand.ifEmpty { "-" }.uppercase()}", t) }
            TallyRow(stringResource(R.string.pay_by_cash), s.cash)
            HorizontalDivider()
            s.taxes.forEach { (rate, tax) ->
                Row(Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.tax_of_rate, rate.percent), Modifier.weight(1f))
                    Text(tax.display())
                }
            }
            HorizontalDivider()
            TallyRow(stringResource(R.string.status_refunded), s.refunded)
            TallyRow(stringResource(R.string.kind_deposit), s.deposits)
            TallyRow(stringResource(R.string.kind_withdrawal), s.withdrawals)
            if (s.incomplete.count > 0) TallyRow(stringResource(R.string.status_incomplete), s.incomplete)
        }
    }
}

@Composable
private fun TallyRow(label: String, t: Tally, style: androidx.compose.ui.text.TextStyle = MaterialTheme.typography.bodyLarge) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(1f), style = style)
        Text(stringResource(R.string.count, t.count), style = style)
        Text(t.amount.display(), style = style)
    }
}

@Composable
fun BackupScreen(state: ReportsUiState, onRun: (BackupAction) -> Unit, onBack: () -> Unit) {
    var confirmImport by remember { mutableStateOf(false) }
    StaffPage(stringResource(R.string.backup), onBack = { if (!state.busy) onBack() }) {
        listOf(
            BackupAction.EXPORT_PRODUCTS to R.string.export_products,
            BackupAction.IMPORT_PRODUCTS to R.string.import_products,
            BackupAction.EXPORT_TRANSACTIONS to R.string.export_transactions,
        ).forEach { (action, label) ->
            PosButton(
                kind = PosButtonKind.Normal,
                onClick = { if (action == BackupAction.IMPORT_PRODUCTS) confirmImport = true else onRun(action) },
                enabled = !state.busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
            ) { Text(stringResource(label)) }
        }
        state.backupResult?.let { r ->
            val ok = r.count != null
            Text(
                if (ok) stringResource(R.string.backup_done, r.count ?: 0) else stringResource(R.string.backup_failed),
                color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            )
        }
    }
    if (confirmImport) {
        AlertDialog(
            onDismissRequest = { confirmImport = false },
            text = { Text(stringResource(R.string.confirm_import_products)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmImport = false
                    onRun(BackupAction.IMPORT_PRODUCTS)
                }) { Text(stringResource(R.string.import_products)) }
            },
            dismissButton = { TextButton(onClick = { confirmImport = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
