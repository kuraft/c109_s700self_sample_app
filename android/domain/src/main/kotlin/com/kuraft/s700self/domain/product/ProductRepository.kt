package com.kuraft.s700self.domain.product

import kotlinx.coroutines.flow.Flow

interface ProductRepository {
    fun observeAll(): Flow<List<Product>>
    suspend fun save(product: Product)
    suspend fun delete(id: ProductId)
}
