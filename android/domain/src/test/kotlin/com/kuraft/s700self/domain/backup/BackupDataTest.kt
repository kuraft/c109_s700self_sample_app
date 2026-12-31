package com.kuraft.s700self.domain.backup

import com.kuraft.s700self.domain.money.TaxRate
import com.kuraft.s700self.domain.money.Yen
import com.kuraft.s700self.domain.product.Product
import com.kuraft.s700self.domain.product.ProductId
import com.kuraft.s700self.domain.testing.FakeProducts
import com.kuraft.s700self.domain.testing.FakeTransactions
import com.kuraft.s700self.domain.transaction.Transaction
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class BackupDataTest {
    private fun product(id: String, name: String) = Product(ProductId(id), name, Yen(100), TaxRate.STANDARD, null, 0)

    private class FakeBackup : Backup {
        var products = emptyList<Product>()
        var transactions = emptyList<Transaction>()
        override suspend fun exportProducts(products: List<Product>) {
            this.products = products
        }
        override suspend fun latestProducts() = products
        override suspend fun exportTransactions(transactions: List<Transaction>) {
            this.transactions = transactions
        }
    }

    @Test
    fun importReplacesProducts() = runTest {
        val repo = FakeProducts(listOf(product("a", "A"), product("b", "B")))
        val backup = FakeBackup().apply { products = listOf(product("b", "B2"), product("c", "C")) }
        val data = BackupData(backup, repo, FakeTransactions())
        assertEquals(2, data.importProducts())
        assertEquals(listOf("B2", "C"), repo.flow.value.map { it.name }.sorted())
    }

    @Test(expected = IllegalArgumentException::class)
    fun emptyImportIsRejected() = runTest {
        val repo = FakeProducts(listOf(product("a", "A")))
        BackupData(FakeBackup(), repo, FakeTransactions()).importProducts()
    }

    @Test
    fun exportSendsAllProducts() = runTest {
        val backup = FakeBackup()
        BackupData(backup, FakeProducts(listOf(product("a", "A"))), FakeTransactions()).exportProducts()
        assertEquals(listOf("A"), backup.products.map { it.name })
    }
}
