package com.kuraft.s700self.domain.product

import com.kuraft.s700self.domain.money.TaxRate
import com.kuraft.s700self.domain.money.Yen
import kotlinx.coroutines.flow.first

class ManageProducts(private val products: ProductRepository, private val newId: () -> ProductId) {
    suspend fun add(name: String, price: Yen, taxRate: TaxRate): Product {
        val nextOrder = (products.observeAll().first().maxOfOrNull { it.sortOrder } ?: -1) + 1
        return Product(newId(), name.trim(), price, taxRate, featuredSlot = null, sortOrder = nextOrder)
            .also { products.save(it) }
    }

    suspend fun update(product: Product) = products.save(product.copy(name = product.name.trim()))

    suspend fun delete(id: ProductId) = products.delete(id)

    /**
     * Saves the order of the full list and the recommendations: [featured] holds one entry per
     * slot (① first), null for an empty slot. Empty slots are closed up on the first screen.
     */
    suspend fun arrange(order: List<ProductId>, featured: List<ProductId?>) {
        require(featured.size <= Catalog.MAX_FEATURED) { "too many featured slots" }
        val picked = featured.filterNotNull()
        require(picked.size == picked.toSet().size) { "a product is in two slots" }
        val slots = picked.associateWith { id -> featured.indexOf(id) }
        val current = products.observeAll().first().associateBy { it.id }
        val ordered = order.filter { it in current }
        val rest = (current.keys - ordered.toSet()).sortedBy { current.getValue(it).sortOrder } // added meanwhile: keep them, last
        (ordered + rest).forEachIndexed { index, id ->
            val product = current.getValue(id)
            val arranged = product.copy(sortOrder = index, featuredSlot = slots[id])
            if (arranged != product) products.save(arranged)
        }
    }
}
