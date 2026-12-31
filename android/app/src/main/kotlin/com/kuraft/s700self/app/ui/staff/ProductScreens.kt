package com.kuraft.s700self.app.ui.staff

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.kuraft.s700self.app.R
import com.kuraft.s700self.app.ui.display
import com.kuraft.s700self.app.ui.theme.PosButton
import com.kuraft.s700self.app.ui.theme.PosButtonKind
import com.kuraft.s700self.domain.money.TaxRate
import com.kuraft.s700self.domain.product.Product
import com.kuraft.s700self.domain.product.ProductId

@Composable
fun ProductsScreen(products: List<Product>, onEdit: (ProductId?) -> Unit, onBack: () -> Unit) {
    StaffPage(stringResource(R.string.products), onBack) {
        PosButton(onClick = { onEdit(null) }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
            Text(stringResource(R.string.add_product))
        }
        LazyColumn {
            itemsIndexed(products, key = { _, p -> p.id.value }) { _, p ->
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { onEdit(p.id) }.padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(p.name, Modifier.weight(1f))
                    Text("${p.taxRate.percent}%")
                    Text(p.price.display())
                }
                HorizontalDivider()
            }
        }
    }
}

@Composable
fun ProductEditScreen(
    product: Product?,
    onSave: (ProductId?, String, Long, TaxRate) -> Unit,
    onDelete: (ProductId) -> Unit,
    onBack: () -> Unit,
) {
    var name by remember(product?.id) { mutableStateOf(product?.name.orEmpty()) }
    var price by remember(product?.id) { mutableStateOf(product?.price?.amount?.toString().orEmpty()) }
    var rate by remember(product?.id) { mutableStateOf(product?.taxRate ?: TaxRate.STANDARD) }
    var confirmDelete by remember { mutableStateOf(false) }
    val priceValue = price.toLongOrNull()?.takeIf { it > 0 }
    StaffPage(stringResource(if (product == null) R.string.add_product else R.string.edit_product), onBack) {
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text(stringResource(R.string.product_name)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = price,
            onValueChange = { v -> price = v.filter(Char::isDigit).take(7) },
            label = { Text(stringResource(R.string.price_tax_included)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf(TaxRate.STANDARD, TaxRate.REDUCED).forEach { r ->
                FilterChip(selected = rate == r, onClick = { rate = r }, label = { Text("${r.percent}%") })
            }
        }
        PosButton(
            onClick = { onSave(product?.id, name, priceValue ?: return@PosButton, rate) },
            enabled = name.isNotBlank() && priceValue != null,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        ) { Text(stringResource(R.string.save)) }
        if (product != null) {
            PosButton(
                onClick = { confirmDelete = true },
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                kind = PosButtonKind.Cancel,
            ) {
                Text(stringResource(R.string.delete))
            }
        }
    }
    if (confirmDelete && product != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            text = { Text(stringResource(R.string.confirm_delete_product, product.name)) },
            confirmButton = { TextButton(onClick = { onDelete(product.id) }) { Text(stringResource(R.string.delete)) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
