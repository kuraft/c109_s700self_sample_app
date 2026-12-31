package com.kuraft.s700self.domain.backup

import com.kuraft.s700self.domain.product.Product
import com.kuraft.s700self.domain.product.ProductRepository
import com.kuraft.s700self.domain.transaction.Transaction
import com.kuraft.s700self.domain.transaction.TransactionRepository
import kotlinx.coroutines.flow.first
import java.time.Instant

interface Backup {
    suspend fun exportProducts(products: List<Product>)
    suspend fun latestProducts(): List<Product>
    suspend fun exportTransactions(transactions: List<Transaction>)
}

class BackupData(
    private val backup: Backup,
    private val products: ProductRepository,
    private val transactions: TransactionRepository,
) {
    suspend fun exportProducts(): Int {
        val all = products.observeAll().first()
        backup.exportProducts(all)
        return all.size
    }

    suspend fun importProducts(): Int {
        val incoming = backup.latestProducts()
        require(incoming.isNotEmpty()) { "export has no products" }
        val ids = incoming.map { it.id }.toSet()
        val stale = products.observeAll().first().filter { it.id !in ids }
        incoming.forEach { products.save(it) }
        stale.forEach { products.delete(it.id) }
        return incoming.size
    }

    suspend fun exportTransactions(): Int {
        val all = transactions.between(Instant.EPOCH, Instant.ofEpochMilli(Long.MAX_VALUE))
        backup.exportTransactions(all)
        return all.size
    }
}
