package com.kuraft.s700self.app.ui.customer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import com.kuraft.s700self.app.ui.theme.S700SelfTheme
import com.kuraft.s700self.domain.money.Yen

@Composable
fun PaymentMethodScreen(
    total: Yen,
    failure: PaymentFailure?,
    canGoBack: Boolean,
    onBack: () -> Unit,
    onCard: () -> Unit,
    onCash: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        if (canGoBack) {
            BackButton(onBack, Modifier.padding(16.dp))
        } else {
            Spacer(Modifier.heightIn(min = 88.dp))
        }
        Column(
            modifier = Modifier.weight(1f).fillMaxWidth().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(R.string.total), style = MaterialTheme.typography.titleLarge)
                Text(total.display(), style = MaterialTheme.typography.displayLarge)
            }
            if (failure != null) {
                Notice(
                    stringResource(
                        when (failure) {
                            PaymentFailure.Card -> R.string.card_failed
                            PaymentFailure.CashUnavailable -> R.string.cash_unavailable
                        },
                    ),
                    PosColors.DestructiveSubtle,
                    PosColors.DestructiveOnSubtle,
                )
            }
            PosButton(stringResource(R.string.pay_by_card), onCard, Modifier.fillMaxWidth().height(96.dp), big = true)
            PosButton(stringResource(R.string.pay_by_cash), onCash, Modifier.fillMaxWidth().height(96.dp), big = true)
        }
    }
}

@Preview(widthDp = 360, heightDp = 640)
@Composable
private fun PaymentMethodScreenPreview() {
    S700SelfTheme { PaymentMethodScreen(Yen(1200), failure = PaymentFailure.Card, canGoBack = false, {}, {}, {}) }
}
