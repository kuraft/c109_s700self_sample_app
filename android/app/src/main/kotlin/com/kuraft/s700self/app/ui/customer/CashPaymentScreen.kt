package com.kuraft.s700self.app.ui.customer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.kuraft.s700self.app.R
import com.kuraft.s700self.app.ui.display
import com.kuraft.s700self.app.ui.theme.Notice
import com.kuraft.s700self.app.ui.theme.PosButton
import com.kuraft.s700self.app.ui.theme.PosColors
import com.kuraft.s700self.app.ui.theme.PosPanel
import com.kuraft.s700self.app.ui.theme.S700SelfTheme
import com.kuraft.s700self.domain.money.Yen

@Composable
fun CashPaymentScreen(total: Yen, inserted: Yen, canConfirm: Boolean, rejecting: Boolean = false, onConfirm: () -> Unit) {
    val enough = canConfirm && inserted >= total
    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
    ) {
        PosPanel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                AmountRow(stringResource(R.string.total), total)
                AmountRow(stringResource(R.string.inserted), inserted)
                if (inserted > total) AmountRow(stringResource(R.string.change), inserted - total)
            }
        }
        if (rejecting) {
            Notice(stringResource(R.string.cash_rejected), PosColors.WarningSubtle, PosColors.WarningOnSubtle, Modifier.fillMaxWidth())
        }
        PosButton(stringResource(R.string.confirm), onConfirm, Modifier.fillMaxWidth().height(112.dp), enabled = enough, big = true)
    }
}

@Composable
private fun AmountRow(label: String, amount: Yen) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        Text(label, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        Text(amount.display(), style = MaterialTheme.typography.displayMedium)
    }
}

@Preview(widthDp = 360, heightDp = 640)
@Composable
private fun CashPaymentScreenPreview() {
    S700SelfTheme { CashPaymentScreen(Yen(1200), Yen(2000), canConfirm = true) {} }
}
