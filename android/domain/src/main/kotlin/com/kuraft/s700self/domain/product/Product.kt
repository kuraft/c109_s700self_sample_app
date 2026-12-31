package com.kuraft.s700self.domain.product

import com.kuraft.s700self.domain.money.TaxRate
import com.kuraft.s700self.domain.money.Yen

/**
 * [featuredSlot] is the product's place among the recommendations on the first screen
 * (0 = ①, up to [Catalog.MAX_FEATURED] - 1), or null when it is not recommended.
 * It is independent of [sortOrder], which orders the full product list.
 */
data class Product(
    val id: ProductId,
    val name: String,
    val price: Yen,
    val taxRate: TaxRate,
    val featuredSlot: Int?,
    val sortOrder: Int,
) {
    init {
        require(name.isNotBlank()) { "name is blank" }
        require(price.amount > 0) { "price must be positive: $price" }
        require(featuredSlot == null || featuredSlot in 0 until Catalog.MAX_FEATURED) { "bad featured slot: $featuredSlot" }
    }

    val featured: Boolean get() = featuredSlot != null
}

@JvmInline
value class ProductId(val value: String)
