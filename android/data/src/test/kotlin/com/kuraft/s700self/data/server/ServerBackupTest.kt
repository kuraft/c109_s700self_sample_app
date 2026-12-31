package com.kuraft.s700self.data.server

import com.kuraft.s700self.domain.money.TaxRate
import com.kuraft.s700self.domain.money.Yen
import com.kuraft.s700self.domain.product.Product
import com.kuraft.s700self.domain.product.ProductId
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class ServerBackupTest {
    private val server = MockWebServer()
    private lateinit var backup: ServerBackup

    @Before
    fun setUp() {
        server.start()
        backup = ServerBackup(ServerClient(server.url("/").toString()))
    }

    @After
    fun tearDown() = server.shutdown()

    @Test
    fun productsRoundTrip() = runTest {
        val products = listOf(Product(ProductId("p1"), "コーヒー", Yen(300), TaxRate.REDUCED, 1, 2))
        server.enqueue(MockResponse().setBody("""{"file":"x"}"""))
        backup.exportProducts(products)
        val put = server.takeRequest()
        assertEquals("PUT", put.method)
        assertEquals("/v1/exports/products", put.requestUrl!!.encodedPath)

        server.enqueue(MockResponse().setBody(put.body.readUtf8()))
        assertEquals(products, backup.latestProducts())
    }

    @Test
    fun olderFileWithoutSlotsGivesSlotsInListOrder() = runTest {
        val row = { id: String, featured: Boolean, order: Int ->
            """{"id":"$id","name":"$id","price_yen":100,"tax_rate_percent":10,"featured":$featured,"sort_order":$order}"""
        }
        val body = """{"version":1,"products":[${row("c", true, 2)},${row("a", true, 0)},${row("b", false, 1)}]}"""
        server.enqueue(MockResponse().setBody(body))
        val slots = backup.latestProducts().associate { it.id.value to it.featuredSlot }
        assertEquals(mapOf("c" to 1, "a" to 0, "b" to null), slots)
    }
}
