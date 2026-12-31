package com.kuraft.s700self.domain.cart

import com.kuraft.s700self.domain.money.TaxRate
import com.kuraft.s700self.domain.money.Yen
import com.kuraft.s700self.domain.money.sum
import com.kuraft.s700self.domain.product.Product
import com.kuraft.s700self.domain.product.ProductId

data class CartLine(val product: Product, val quantity: Int) {
    init {
        require(quantity > 0) { "quantity must be positive: $quantity" }
    }

    val subtotal: Yen get() = product.price * quantity
}

data class TaxSummary(val rate: TaxRate, val taxIncludedTotal: Yen, val tax: Yen)

data class Cart(val lines: List<CartLine> = emptyList()) {
    val isEmpty: Boolean get() = lines.isEmpty()
    val itemCount: Int get() = lines.sumOf { it.quantity }
    val total: Yen get() = lines.map { it.subtotal }.sum()

    val taxSummaries: List<TaxSummary>
        get() = lines.groupBy { it.product.taxRate }
            .toSortedMap(reverseOrder())
            .map { (rate, group) ->
                val totalForRate = group.map { it.subtotal }.sum()
                TaxSummary(rate, totalForRate, rate.includedTaxOf(totalForRate))
            }

    fun quantityOf(id: ProductId): Int = lines.firstOrNull { it.product.id == id }?.quantity ?: 0

    fun add(product: Product): Cart {
        val index = lines.indexOfFirst { it.product.id == product.id }
        if (index < 0) return Cart(lines + CartLine(product, 1))
        return Cart(lines.toMutableList().also { it[index] = it[index].copy(quantity = it[index].quantity + 1) })
    }

    fun decrement(id: ProductId): Cart {
        val line = lines.firstOrNull { it.product.id == id } ?: return this
        if (line.quantity == 1) return remove(id)
        return Cart(lines.map { if (it.product.id == id) it.copy(quantity = it.quantity - 1) else it })
    }

    fun remove(id: ProductId): Cart = Cart(lines.filterNot { it.product.id == id })

    fun refresh(products: List<Product>): Cart {
        val byId = products.associateBy { it.id }
        return Cart(lines.mapNotNull { line -> byId[line.product.id]?.let { line.copy(product = it) } })
    }
}
