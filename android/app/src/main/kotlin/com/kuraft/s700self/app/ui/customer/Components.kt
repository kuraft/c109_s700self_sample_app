package com.kuraft.s700self.app.ui.customer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.kuraft.s700self.app.R
import com.kuraft.s700self.app.ui.display
import com.kuraft.s700self.app.ui.theme.PosButton
import com.kuraft.s700self.app.ui.theme.PosButtonKind
import com.kuraft.s700self.app.ui.theme.PosColors
import com.kuraft.s700self.domain.cart.Cart

@Composable
fun CartBar(cart: Cart, actionLabel: String, onAction: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(PosColors.Card)) {
        HorizontalDivider(thickness = 2.dp, color = PosColors.BorderStrong)
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(stringResource(R.string.item_count, cart.itemCount), style = MaterialTheme.typography.bodyLarge)
                Text(stringResource(R.string.total), style = MaterialTheme.typography.bodyLarge)
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                    Text(cart.total.display(), style = MaterialTheme.typography.displaySmall)
                }
            }
            PosButton(actionLabel, onAction, Modifier.fillMaxWidth().height(88.dp), enabled = !cart.isEmpty, big = true)
        }
    }
}

@Composable
fun BackButton(onClick: () -> Unit, modifier: Modifier = Modifier, label: String? = null) {
    PosButton(label ?: stringResource(R.string.back), onClick, modifier.height(56.dp), kind = PosButtonKind.Normal)
}
