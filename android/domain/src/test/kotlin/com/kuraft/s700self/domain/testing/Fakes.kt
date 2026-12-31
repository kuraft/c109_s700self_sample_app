package com.kuraft.s700self.domain.testing

import com.kuraft.s700self.domain.product.Product
import com.kuraft.s700self.domain.product.ProductId
import com.kuraft.s700self.domain.product.ProductRepository
import com.kuraft.s700self.domain.settings.SettingsRepository
import com.kuraft.s700self.domain.settings.StoreSettings
import com.kuraft.s700self.domain.transaction.Transaction
import com.kuraft.s700self.domain.transaction.TransactionId
import com.kuraft.s700self.domain.transaction.TransactionRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

class FakeTransactions : TransactionRepository {
    val saved = MutableStateFlow<List<Transaction>>(emptyList())
    override fun observeRecent(limit: Int): Flow<List<Transaction>> = saved.map { it.reversed().take(limit) }
    override suspend fun get(id: TransactionId) = saved.value.lastOrNull { it.id == id }
    override suspend fun save(transaction: Transaction) = saved.update { list -> list.filterNot { it.id == transaction.id } + transaction }
    override suspend fun between(from: java.time.Instant, until: java.time.Instant) =
        saved.value.filter { it.createdAt >= from && it.createdAt < until }.sortedBy { it.createdAt }
}

class FakeProducts(initial: List<Product> = emptyList()) :
    ProductRepository {
    val flow = MutableStateFlow(initial)
    override fun observeAll(): Flow<List<Product>> = flow
    override suspend fun save(product: Product) =
        flow.update { list -> list.filterNot { it.id == product.id } + product }
    override suspend fun delete(id: ProductId) =
        flow.update { list -> list.filterNot { it.id == id } }
}

class FakeSettings(initial: StoreSettings = StoreSettings("店", null)) : SettingsRepository {
    val flow = MutableStateFlow(initial)
    override fun observe() = flow
    override suspend fun current() = flow.value
    override suspend fun save(settings: StoreSettings) {
        flow.value = settings
    }
}
