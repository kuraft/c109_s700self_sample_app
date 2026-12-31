package com.kuraft.s700self.domain.product

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class ObserveCatalog(private val products: ProductRepository) {
    operator fun invoke(): Flow<Catalog> = products.observeAll().map(Catalog::of)
}
