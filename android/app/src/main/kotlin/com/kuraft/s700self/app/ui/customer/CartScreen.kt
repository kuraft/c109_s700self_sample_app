package com.kuraft.s700self.app.ui.customer

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.kuraft.s700self.app.R
import com.kuraft.s700self.app.ui.display
import com.kuraft.s700self.app.ui.theme.PosButton
import com.kuraft.s700self.app.ui.theme.PosButtonKind
import com.kuraft.s700self.app.ui.theme.PosColors
import com.kuraft.s700self.app.ui.theme.PosPanel
import com.kuraft.s700self.app.ui.theme.S700SelfTheme
import com.kuraft.s700self.domain.cart.Cart
import com.kuraft.s700self.domain.cart.CartLine
import com.kuraft.s700self.domain.product.Product
import com.kuraft.s700self.domain.product.ProductId

@Composable
fun CartScreen(
    cart: Cart,
    onIncrement: (Product) -> Unit,
    onDecrement: (ProductId) -> Unit,
    onBack: () -> Unit,
    onPay: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        BackButton(onBack, Modifier.padding(16.dp))
        PosPanel(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
            LazyColumn {
                items(cart.lines, key = { "product:${it.product.id.value}" }) { line ->
                    CartLineRow(line, { onIncrement(line.product) }, { onDecrement(line.product.id) })
                    HorizontalDivider(color = PosColors.BorderSubtle)
                }
                items(cart.taxSummaries, key = { "tax:${it.rate.percent}" }) { summary ->
                    Text(
                        stringResource(R.string.tax_included, summary.rate.percent, summary.tax.display()),
                        style = MaterialTheme.typography.bodyMedium,
                        color = PosColors.MutedForeground,
                        textAlign = TextAlign.End,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                }
            }
        }
        CartBar(cart, stringResource(R.string.to_payment), onPay)
    }
}

@Composable
private fun CartLineRow(line: CartLine, onIncrement: () -> Unit, onDecrement: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(line.product.name, style = MaterialTheme.typography.titleLarge)
            Text(line.subtotal.display(), style = MaterialTheme.typography.bodyLarge, color = PosColors.MutedForeground)
        }
        StepButton("−", onDecrement)
        Text(
            "${line.quantity}",
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(min = 48.dp),
        )
        StepButton("+", onIncrement)
    }
}

@Composable
private fun StepButton(label: String, onClick: () -> Unit) {
    PosButton(onClick, Modifier.size(56.dp), PosButtonKind.Normal, contentPadding = PaddingValues(0.dp)) {
        Text(label, style = MaterialTheme.typography.headlineMedium)
    }
}

@Preview(widthDp = 360, heightDp = 640)
@Composable
private fun CartScreenPreview() {
    val p = SampleProducts.all
    S700SelfTheme { CartScreen(Cart().add(p[0]).add(p[0]).add(p[3]), {}, {}, {}, {}) }
}
