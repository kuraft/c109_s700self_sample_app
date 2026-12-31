package com.kuraft.s700self.app.ui.customer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kuraft.s700self.app.R
import com.kuraft.s700self.app.ui.display
import com.kuraft.s700self.app.ui.theme.ChevronRight
import com.kuraft.s700self.app.ui.theme.PosButton
import com.kuraft.s700self.app.ui.theme.PosButtonKind
import com.kuraft.s700self.app.ui.theme.PosColors
import com.kuraft.s700self.app.ui.theme.PosTile
import com.kuraft.s700self.app.ui.theme.S700SelfTheme
import com.kuraft.s700self.domain.cart.Cart
import com.kuraft.s700self.domain.product.Catalog
import com.kuraft.s700self.domain.product.Product

@Composable
fun HomeScreen(
    catalog: Catalog,
    cart: Cart,
    onAdd: (Product) -> Unit,
    onShowAll: () -> Unit,
    onCheckout: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.weight(1f).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (catalog.featured.isNotEmpty()) {
                Text(stringResource(R.string.featured), style = MaterialTheme.typography.titleMedium)
            }
            FeaturedRows(catalog.featuredRows, Modifier.weight(1f, fill = false)) { product, modifier ->
                FeaturedTile(product, cart.quantityOf(product.id), { onAdd(product) }, modifier)
            }
            if (catalog.all.size > catalog.featured.size) {
                PosButton(onShowAll, Modifier.fillMaxWidth().height(64.dp), kind = PosButtonKind.Normal) {
                    Text(
                        stringResource(R.string.show_all_products_count, catalog.all.size),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                    )
                    ChevronRight()
                }
            }
        }
        CartBar(cart, stringResource(R.string.to_cart), onCheckout)
    }
}

/**
 * The recommendations: each row is one wide tile or two tiles side by side
 * (see [com.kuraft.s700self.domain.product.FeaturedLayout]). Rows share the height, up to [maxRowHeight].
 */
@Composable
fun <T> FeaturedRows(
    rows: List<List<T>>,
    modifier: Modifier = Modifier,
    maxRowHeight: Dp = 200.dp,
    item: @Composable (T, Modifier) -> Unit,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        rows.forEach { row ->
            Row(Modifier.weight(1f, fill = false).heightIn(max = maxRowHeight), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { item(it, Modifier.weight(1f).fillMaxHeight()) }
            }
        }
    }
}

@Composable
private fun FeaturedTile(product: Product, quantity: Int, onClick: () -> Unit, modifier: Modifier) {
    PosTile(onClick = onClick, modifier = modifier) {
        Box(Modifier.fillMaxSize()) {
            Column(
                Modifier.align(Alignment.Center).padding(horizontal = 12.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(product.name, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                Text(product.price.display(), style = MaterialTheme.typography.bodyLarge, color = PosColors.MutedForeground)
            }
            if (quantity > 0) QuantityBadge(quantity, Modifier.align(Alignment.TopEnd).padding(6.dp))
        }
    }
}

@Composable
fun QuantityBadge(quantity: Int, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.background(PosColors.Primary, CircleShape).defaultMinSize(32.dp, 32.dp).padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text("$quantity", style = MaterialTheme.typography.titleMedium, color = PosColors.Inverse)
    }
}

@Preview(widthDp = 360, heightDp = 640)
@Composable
private fun HomeScreenThreePreview() {
    val catalog = Catalog.of(SampleProducts.all.map { if (it.featuredSlot == 3) it.copy(featuredSlot = null) else it })
    S700SelfTheme {
        HomeScreen(catalog, Cart(), {}, {}, {})
    }
}

@Preview(widthDp = 360, heightDp = 640)
@Composable
private fun HomeScreenPreview() {
    val catalog = Catalog.of(SampleProducts.all)
    S700SelfTheme {
        HomeScreen(catalog, Cart().add(catalog.featured.first()), {}, {}, {})
    }
}
