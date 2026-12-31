package com.kuraft.s700self.data.local

import com.kuraft.s700self.domain.product.Product
import com.kuraft.s700self.domain.product.ProductId
import com.kuraft.s700self.domain.product.ProductRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

internal class RoomProductRepository(private val dao: ProductDao) : ProductRepository {
    override fun observeAll(): Flow<List<Product>> = dao.observeAll().map { rows -> rows.map(ProductEntity::toDomain) }
    override suspend fun save(product: Product) = dao.upsert(ProductEntity.from(product))
    override suspend fun delete(id: ProductId) = dao.delete(id.value)
}
