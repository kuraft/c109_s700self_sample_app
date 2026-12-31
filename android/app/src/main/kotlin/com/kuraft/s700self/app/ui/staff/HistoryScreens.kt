package com.kuraft.s700self.app.ui.staff

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import com.kuraft.s700self.domain.refund.RefundOutcome
import com.kuraft.s700self.domain.transaction.Payment
import com.kuraft.s700self.domain.transaction.Transaction
import com.kuraft.s700self.domain.transaction.TransactionKind
import com.kuraft.s700self.domain.transaction.TransactionStatus
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val listTime = DateTimeFormatter.ofPattern("M/d HH:mm")
private val detailTime = DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm:ss")

@Composable
fun HistoryScreen(history: List<Transaction>, onOpen: (Transaction) -> Unit, onBack: () -> Unit) {
    StaffPage(stringResource(R.string.history), onBack) {
        if (history.isEmpty()) {
            Text(stringResource(R.string.no_history), style = MaterialTheme.typography.bodyLarge)
        }
        LazyColumn {
            items(history, key = { it.id.value }) { t ->
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { onOpen(t) }.padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(listTime.format(t.createdAt.atZone(ZoneId.systemDefault())))
                    Text(kindLabel(t), Modifier.weight(1f))
                    Text(t.total.display())
                }
                HorizontalDivider()
            }
        }
    }
}

@Composable
fun TransactionDetailScreen(
    transaction: Transaction,
    canRefund: Boolean,
    refunding: Boolean,
    refundResult: RefundOutcome?,
    onRefund: () -> Unit,
    canReprint: Boolean,
    reprintResult: Boolean?,
    onReprint: () -> Unit,
    onBack: () -> Unit,
) {
    var confirm by remember { mutableStateOf(false) }
    StaffPage(stringResource(R.string.transaction_detail), onBack) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(detailTime.format(transaction.createdAt.atZone(ZoneId.systemDefault())))
            Text(kindLabel(transaction), style = MaterialTheme.typography.titleMedium)
            transaction.note?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            HorizontalDivider()
            transaction.lines.forEach { line ->
                Row(Modifier.fillMaxWidth()) {
                    Text("${line.name} ×${line.quantity}", Modifier.weight(1f))
                    Text(line.subtotal.display())
                }
            }
            HorizontalDivider()
            Row(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.total), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Text(transaction.total.display(), style = MaterialTheme.typography.titleMedium)
            }
            transaction.taxes.forEach {
                Text(stringResource(R.string.tax_included, it.rate.percent, it.tax.display()))
            }
            HorizontalDivider()
            when (val p = transaction.payment) {
                is Payment.Card -> Text(listOfNotNull(stringResource(R.string.pay_by_card), p.brand, p.last4?.let { "****$it" }).joinToString(" "))
                is Payment.Cash -> {
                    Text(stringResource(R.string.pay_by_cash))
                    Text(stringResource(R.string.cash_received, p.received.display()))
                    Text(stringResource(R.string.cash_change, p.change.display()))
                }
            }
            Text(transaction.id.value, style = MaterialTheme.typography.bodySmall)
            refundResult?.let { RefundResultText(it) }
            reprintResult?.let { ok ->
                Text(
                    stringResource(if (ok) R.string.printed else R.string.print_failed),
                    color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
            }
            if (canReprint) {
                PosButton(
                    onClick = onReprint,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                    kind = PosButtonKind.Normal,
                ) {
                    Text(stringResource(R.string.reprint))
                }
            }
            if (canRefund) {
                PosButton(
                    kind = PosButtonKind.Cancel,
                    onClick = { confirm = true },
                    enabled = !refunding,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                ) { Text(stringResource(if (refunding) R.string.refunding else R.string.refund)) }
            }
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            text = { Text(stringResource(R.string.confirm_refund, transaction.total.display())) },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    onRefund()
                }) { Text(stringResource(R.string.refund)) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun RefundResultText(outcome: RefundOutcome) {
    val (text, ok) = when (outcome) {
        is RefundOutcome.Refunded -> stringResource(R.string.refunded) to true
        is RefundOutcome.ShortChange -> stringResource(R.string.refund_short, outcome.dispensed.display()) to false
        is RefundOutcome.Failed -> stringResource(R.string.refund_failed, outcome.reason) to false
        is RefundOutcome.Unknown -> stringResource(R.string.refund_unknown) to false
        RefundOutcome.CardUnavailable -> stringResource(R.string.refund_card_unavailable) to false
    }
    Text(text, color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
}

@Composable
private fun kindLabel(t: Transaction): String {
    val kind = stringResource(
        when (t.kind) {
            TransactionKind.SALE -> if (t.payment is Payment.Card) R.string.pay_by_card else R.string.pay_by_cash
            TransactionKind.DEPOSIT -> R.string.kind_deposit
            TransactionKind.WITHDRAWAL -> R.string.kind_withdrawal
        },
    )
    val status = when (t.status) {
        TransactionStatus.COMPLETED -> null
        TransactionStatus.INCOMPLETE -> stringResource(R.string.status_incomplete)
        TransactionStatus.REFUNDED -> stringResource(R.string.status_refunded)
    }
    return listOfNotNull(kind, status).joinToString(" ")
}
