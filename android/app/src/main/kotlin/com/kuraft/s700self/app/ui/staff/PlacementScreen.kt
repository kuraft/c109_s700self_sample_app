package com.kuraft.s700self.app.ui.staff

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.kuraft.s700self.app.R
import com.kuraft.s700self.app.ui.customer.FeaturedRows
import com.kuraft.s700self.app.ui.customer.HomeScreen
import com.kuraft.s700self.app.ui.customer.SampleProducts
import com.kuraft.s700self.app.ui.display
import com.kuraft.s700self.app.ui.theme.PosButton
import com.kuraft.s700self.app.ui.theme.PosButtonKind
import com.kuraft.s700self.app.ui.theme.PosColors
import com.kuraft.s700self.app.ui.theme.S700SelfTheme
import com.kuraft.s700self.domain.cart.Cart
import com.kuraft.s700self.domain.product.Catalog
import com.kuraft.s700self.domain.product.FeaturedLayout
import com.kuraft.s700self.domain.product.Product
import com.kuraft.s700self.domain.product.ProductId
import kotlin.math.roundToInt

private enum class PlacementTab { Featured, All }

private val SLOT_MARKS = listOf("①", "②", "③", "④")

/**
 * 商品の配置. The おすすめ tab picks a layout (2×2 or wide top 3) and the
 * product for each slot; the 商品一覧 tab orders the full list by dragging. Nothing is saved until 保存.
 */
@Composable
fun PlacementScreen(products: List<Product>, onSave: (List<ProductId>, List<ProductId?>) -> Unit, onBack: () -> Unit) {
    val order = remember(products) { products.toMutableStateList() }
    val slots = remember(products) {
        val featured = Catalog.of(products).featured.map { it.id }
        mutableStateListOf<ProductId?>().apply { repeat(Catalog.MAX_FEATURED) { add(featured.getOrNull(it)) } }
    }
    var layout by remember(products) {
        mutableStateOf(FeaturedLayout.forCount(slots.count { it != null }.takeIf { it > 0 } ?: Catalog.MAX_FEATURED))
    }
    var tab by remember { mutableStateOf(PlacementTab.Featured) }
    var picking by remember { mutableStateOf<Int?>(null) }
    var previewing by remember { mutableStateOf(false) }
    val byId = order.associateBy { it.id }
    val savedSlots = { slots.take(layout.slots).map { id -> id?.takeIf { it in byId } } }
    // Back closes the picker or the preview instead of leaving the screen and losing the edits.
    BackHandler(enabled = picking != null || previewing) {
        if (picking != null) picking = null else previewing = false
    }

    Box(Modifier.fillMaxSize()) {
        StaffPage(stringResource(R.string.placement), onBack) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TabButton(stringResource(R.string.featured), tab == PlacementTab.Featured, Modifier.weight(1f)) { tab = PlacementTab.Featured }
                TabButton(stringResource(R.string.placement_all), tab == PlacementTab.All, Modifier.weight(1f)) { tab = PlacementTab.All }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (tab) {
                    PlacementTab.Featured -> FeaturedTab(
                        layout = layout,
                        slots = slots.take(layout.slots).map { id -> id?.let { byId[it] } },
                        onLayout = { layout = it },
                        onPick = { picking = it },
                    )
                    PlacementTab.All -> OrderTab(order)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PosButton(stringResource(R.string.placement_preview), { previewing = true }, Modifier.height(56.dp), kind = PosButtonKind.Normal)
                PosButton(stringResource(R.string.save), { onSave(order.map { it.id }, savedSlots()) }, Modifier.weight(1f).height(56.dp))
            }
        }
        picking?.let { slot ->
            ProductPicker(
                title = stringResource(R.string.placement_pick_title, SLOT_MARKS[slot]),
                products = order,
                slotOf = { id -> slots.take(layout.slots).indexOf(id).takeIf { it >= 0 } },
                current = slots[slot],
                onPick = { id ->
                    val other = slots.indexOf(id)
                    // swap; a slot hidden by the 3-tile layout is just emptied
                    if (other >= 0) slots[other] = if (other < layout.slots) slots[slot] else null
                    slots[slot] = id
                    picking = null
                },
                onClear = { slots[slot] = null; picking = null },
                onClose = { picking = null },
            )
        }
        if (previewing) {
            val draft = Catalog.of(
                order.mapIndexed { index, p ->
                    p.copy(sortOrder = index, featuredSlot = savedSlots().indexOf(p.id).takeIf { it >= 0 })
                },
            )
            Column(Modifier.fillMaxSize().background(PosColors.Background).clickable(remember { MutableInteractionSource() }, null) {}) {
                Row(
                    Modifier.fillMaxWidth().background(PosColors.Strong).padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.placement_preview), color = PosColors.Inverse, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    PosButton(stringResource(R.string.close), { previewing = false }, Modifier.height(48.dp), kind = PosButtonKind.Normal)
                }
                Box(Modifier.weight(1f)) {
                    HomeScreen(draft, Cart(), onAdd = {}, onShowAll = {}, onCheckout = {})
                }
            }
        }
    }
}

@Composable
private fun TabButton(text: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    PosButton(
        onClick = onClick,
        modifier = modifier.height(48.dp).semantics { this.selected = selected },
        kind = if (selected) PosButtonKind.Primary else PosButtonKind.Normal,
    ) { Text(text, style = MaterialTheme.typography.titleMedium) }
}

@Composable
private fun FeaturedTab(layout: FeaturedLayout, slots: List<Product?>, onLayout: (FeaturedLayout) -> Unit, onPick: (Int) -> Unit) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FeaturedLayout.entries.forEach { option ->
                LayoutOption(option, option == layout, Modifier.weight(1f)) { onLayout(option) }
            }
        }
        FeaturedRows(layout.rows(slots.indices.toList()), Modifier.weight(1f, fill = false), maxRowHeight = 160.dp) { index, modifier ->
            SlotTile(index, slots[index], modifier) { onPick(index) }
        }
        Text(
            stringResource(if (slots.any { it == null }) R.string.placement_empty_hint else R.string.placement_pick_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = PosColors.MutedForeground,
        )
    }
}

@Composable
private fun LayoutOption(layout: FeaturedLayout, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val label = stringResource(if (layout == FeaturedLayout.Grid2x2) R.string.placement_layout_grid else R.string.placement_layout_wide_top)
    Card(
        onClick = onClick,
        modifier = modifier.semantics { this.selected = selected; contentDescription = label },
        shape = MaterialTheme.shapes.small,
        colors = CardDefaults.cardColors(containerColor = if (selected) PosColors.PrimarySubtle else PosColors.Control),
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) PosColors.Primary else PosColors.ControlBorder),
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.width(36.dp).height(36.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                layout.rows((0 until layout.slots).toList()).forEach { row ->
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        row.forEach { _ -> Box(Modifier.weight(1f).fillMaxHeight().background(PosColors.ControlBorder, MaterialTheme.shapes.extraSmall)) }
                    }
                }
            }
            Text(label, style = MaterialTheme.typography.bodyLarge, color = if (selected) PosColors.Link else PosColors.Foreground)
        }
    }
}

@Composable
private fun SlotTile(index: Int, product: Product?, modifier: Modifier, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = if (product == null) PosColors.Muted else PosColors.Control, contentColor = PosColors.Foreground),
        border = BorderStroke(1.dp, PosColors.ControlBorder),
    ) {
        Box(Modifier.fillMaxSize().padding(12.dp)) {
            Text(SLOT_MARKS[index], style = MaterialTheme.typography.titleMedium, color = PosColors.MutedForeground, modifier = Modifier.align(Alignment.TopEnd))
            Column(Modifier.align(Alignment.CenterStart).padding(end = 24.dp)) {
                if (product != null) {
                    Text(product.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(product.price.display(), style = MaterialTheme.typography.bodyLarge, color = PosColors.MutedForeground)
                } else {
                    Text(stringResource(R.string.placement_empty_slot), style = MaterialTheme.typography.titleMedium, color = PosColors.MutedForeground)
                }
            }
        }
    }
}

/** The full list, reordered by dragging a row by its ≡ handle. */
@Composable
private fun OrderTab(order: MutableList<Product>) {
    val rowHeight = 56.dp
    val gap = 8.dp
    val step = with(LocalDensity.current) { (rowHeight + gap).toPx() }
    var dragging by remember { mutableStateOf<ProductId?>(null) }
    var offset by remember { mutableFloatStateOf(0f) }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.placement_drag_hint), style = MaterialTheme.typography.bodyMedium, color = PosColors.MutedForeground)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(gap)) {
            order.forEach { product ->
                key(product.id.value) {
                    val isDragged = dragging == product.id
                    Row(
                        Modifier
                            .zIndex(if (isDragged) 1f else 0f)
                            .offset { IntOffset(0, if (isDragged) offset.roundToInt() else 0) }
                            .then(if (isDragged) Modifier.shadow(6.dp, MaterialTheme.shapes.small) else Modifier)
                            .fillMaxWidth()
                            .height(rowHeight)
                            .background(PosColors.Control, MaterialTheme.shapes.small)
                            .border(if (isDragged) 2.dp else 1.dp, if (isDragged) PosColors.Primary else PosColors.Border, MaterialTheme.shapes.small)
                            .padding(end = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val handleLabel = stringResource(R.string.placement_drag_handle, product.name)
                        val moveUpLabel = stringResource(R.string.placement_move_up)
                        val moveDownLabel = stringResource(R.string.placement_move_down)
                        Box(
                            Modifier
                                .size(width = 52.dp, height = rowHeight)
                                .semantics {
                                    contentDescription = handleLabel
                                    // Dragging is not available to screen readers: offer one-step moves instead.
                                    customActions = listOf(
                                        CustomAccessibilityAction(moveUpLabel) {
                                            val i = order.indexOfFirst { it.id == product.id }
                                            (i > 0).also { if (it) order.add(i - 1, order.removeAt(i)) }
                                        },
                                        CustomAccessibilityAction(moveDownLabel) {
                                            val i = order.indexOfFirst { it.id == product.id }
                                            (i in 0 until order.lastIndex).also { if (it) order.add(i + 1, order.removeAt(i)) }
                                        },
                                    )
                                }
                                .pointerInput(product.id) {
                                    detectDragGestures(
                                        onDragStart = { dragging = product.id; offset = 0f },
                                        onDragEnd = { dragging = null; offset = 0f },
                                        onDragCancel = { dragging = null; offset = 0f },
                                    ) { change, amount ->
                                        change.consume()
                                        offset += amount.y
                                        var index = order.indexOfFirst { it.id == product.id }
                                        while (offset > step / 2 && index < order.lastIndex) {
                                            order.add(index + 1, order.removeAt(index)); index++; offset -= step
                                        }
                                        while (offset < -step / 2 && index > 0) {
                                            order.add(index - 1, order.removeAt(index)); index--; offset += step
                                        }
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                repeat(3) { Box(Modifier.size(width = 18.dp, height = 2.dp).background(PosColors.MutedForeground)) }
                            }
                        }
                        Text(product.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text(product.price.display(), style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun ProductPicker(
    title: String,
    products: List<Product>,
    slotOf: (ProductId) -> Int?,
    current: ProductId?,
    onPick: (ProductId) -> Unit,
    onClear: () -> Unit,
    onClose: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    Box(
        Modifier.fillMaxSize().background(Color(0x8C14181C)).clickable(remember { MutableInteractionSource() }, null, onClick = onClose),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.78f)
                .background(PosColors.Background, MaterialTheme.shapes.large)
                .clickable(remember { MutableInteractionSource() }, null) {}
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                PosButton(stringResource(R.string.close), onClose, Modifier.height(48.dp), kind = PosButtonKind.Normal)
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text(stringResource(R.string.placement_search)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            LazyColumn(Modifier.weight(1f).border(1.dp, PosColors.Border, MaterialTheme.shapes.small)) {
                items(products.filter { query.isBlank() || it.name.contains(query.trim(), ignoreCase = true) }, key = { it.id.value }) { p ->
                    val slot = slotOf(p.id)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .background(if (p.id == current) PosColors.PrimarySubtle else PosColors.Control)
                            .clickable(role = Role.Button) { onPick(p.id) }
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(p.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        if (slot != null) {
                            Text(stringResource(R.string.placement_now_in, SLOT_MARKS[slot]), style = MaterialTheme.typography.bodyMedium, color = PosColors.MutedForeground)
                        }
                        Text(p.price.display(), style = MaterialTheme.typography.titleMedium)
                    }
                    HorizontalDivider(color = PosColors.BorderSubtle)
                }
            }
            if (current != null) {
                PosButton(stringResource(R.string.placement_clear_slot), onClear, Modifier.fillMaxWidth().height(52.dp), kind = PosButtonKind.Normal)
            }
        }
    }
}

@Preview(widthDp = 360, heightDp = 640)
@Composable
private fun PlacementScreenPreview() {
    S700SelfTheme { PlacementScreen(SampleProducts.all, { _, _ -> }, {}) }
}
