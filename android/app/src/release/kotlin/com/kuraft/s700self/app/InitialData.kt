package com.kuraft.s700self.app

import com.kuraft.s700self.domain.product.ProductRepository

object InitialData {
    @Suppress("UNUSED_PARAMETER")
    suspend fun seed(products: ProductRepository) = Unit
}
