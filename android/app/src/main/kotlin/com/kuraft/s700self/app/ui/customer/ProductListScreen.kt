package com.kuraft.s700self.app.ui.customer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import com.kuraft.s700self.app.ui.theme.PosColors
import com.kuraft.s700self.app.ui.theme.PosTile
import com.kuraft.s700self.app.ui.theme.S700SelfTheme
import com.kuraft.s700self.domain.cart.Cart
import com.kuraft.s700self.domain.product.Product

@Composable
fun ProductListScreen(
    products: List<Product>,
    cart: Cart,
    onAdd: (Product) -> Unit,
    onBack: () -> Unit,
    onCheckout: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        BackButton(onBack, Modifier.padding(16.dp))
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(products, key = { it.id.value }) { product ->
                PosTile(onClick = { onAdd(product) }, modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp)) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(product.name, style = MaterialTheme.typography.titleLarge)
                            Text(product.price.display(), style = MaterialTheme.typography.bodyLarge, color = PosColors.MutedForeground)
                        }
                        val quantity = cart.quantityOf(product.id)
                        if (quantity > 0) QuantityBadge(quantity)
                    }
                }
            }
        }
        CartBar(cart, stringResource(R.string.to_cart), onCheckout)
    }
}

@Preview(widthDp = 360, heightDp = 640)
@Composable
private fun ProductListScreenPreview() {
    S700SelfTheme { ProductListScreen(SampleProducts.all, Cart(), {}, {}, {}) }
}
