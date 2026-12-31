package com.kuraft.s700self.app

import com.kuraft.s700self.app.ui.customer.SampleProducts
import com.kuraft.s700self.domain.product.ProductRepository
import kotlinx.coroutines.flow.first

object InitialData {
    suspend fun seed(products: ProductRepository) {
        if (products.observeAll().first().isEmpty()) SampleProducts.all.forEach { products.save(it) }
    }
}
