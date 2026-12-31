package com.kuraft.s700self.data.server

import com.kuraft.s700self.domain.backup.Backup
import com.kuraft.s700self.domain.money.TaxRate
import com.kuraft.s700self.domain.money.Yen
import com.kuraft.s700self.domain.product.Catalog
import com.kuraft.s700self.domain.product.Product
import com.kuraft.s700self.domain.product.ProductId
import com.kuraft.s700self.domain.transaction.Payment
import com.kuraft.s700self.domain.transaction.Transaction
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.io.IOException

class ServerBackup(private val client: ServerClient) : Backup {
    private val json get() = client.json

    override suspend fun exportProducts(products: List<Product>) {
        put("products", json.encodeToString(ProductsFile(VERSION, products.map(ProductJson::from))))
    }

    override suspend fun latestProducts(): List<Product> {
        val res = client.call("GET", "v1/exports/products/latest")
        if (res.code !in 200..299) throw IOException("latest products: HTTP ${res.code}")
        val file = json.decodeFromString<ProductsFile>(res.body)
        if (file.version != VERSION) throw IOException("latest products: unsupported version ${file.version}")
        return ProductJson.toDomain(file.products)
    }

    override suspend fun exportTransactions(transactions: List<Transaction>) {
        put("transactions", json.encodeToString(TransactionsFile(VERSION, transactions.map(TransactionJson::from))))
    }

    private suspend fun put(kind: String, body: String) {
        val res = client.call("PUT", "v1/exports/$kind", client.jsonBody(body), slow = true)
        if (res.code !in 200..299) throw IOException("export $kind: HTTP ${res.code}")
    }

    private companion object {
        const val VERSION = 1
    }
}

@Serializable
private data class ProductsFile(val version: Int, val products: List<ProductJson>)

/**
 * `featured` is kept for files written before slots existed and for readers that only know it;
 * `featured_slot` (0 = ①) is the place among the recommendations.
 */
@Serializable
private data class ProductJson(
    val id: String,
    val name: String,
    @SerialName("price_yen") val priceYen: Long,
    @SerialName("tax_rate_percent") val taxRatePercent: Int,
    val featured: Boolean,
    @SerialName("sort_order") val sortOrder: Int,
    @SerialName("featured_slot") val featuredSlot: Int? = null,
) {
    companion object {
        fun from(p: Product) = ProductJson(p.id.value, p.name, p.price.amount, p.taxRate.percent, p.featured, p.sortOrder, p.featuredSlot)

        /** An older file has only `featured`: those products take the free slots in list order. */
        fun toDomain(products: List<ProductJson>): List<Product> {
            val valid = products.map { it.featuredSlot?.takeIf { slot -> slot in 0 until Catalog.MAX_FEATURED } }
            val taken = valid.filterNotNull().toMutableSet()
            val legacy = products.indices
                .filter { products[it].featured && valid[it] == null }
                .sortedWith(compareBy({ products[it].sortOrder }, { products[it].name }))
            val slots = valid.toMutableList()
            legacy.forEach { i ->
                val free = (0 until Catalog.MAX_FEATURED).firstOrNull { it !in taken } ?: return@forEach
                slots[i] = free
                taken += free
            }
            return products.mapIndexed { i, p ->
                Product(ProductId(p.id), p.name, Yen(p.priceYen), TaxRate(p.taxRatePercent), slots[i], p.sortOrder)
            }
        }
    }
}

@Serializable
private data class TransactionsFile(val version: Int, val transactions: List<TransactionJson>)

@Serializable
private data class TransactionJson(
    val id: String,
    @SerialName("created_at") val createdAt: String,
    val kind: String,
    val status: String,
    @SerialName("total_yen") val totalYen: Long,
    val lines: List<TransactionLineJson>,
    val taxes: List<TransactionTaxJson>,
    val payment: TransactionPaymentJson,
    val note: String? = null,
) {
    companion object {
        fun from(t: Transaction) = TransactionJson(
            id = t.id.value,
            createdAt = t.createdAt.toString(),
            kind = t.kind.name.lowercase(),
            status = t.status.name.lowercase(),
            totalYen = t.total.amount,
            lines = t.lines.map {
                TransactionLineJson(it.productId.value, it.name, it.unitPrice.amount, it.taxRate.percent, it.quantity)
            },
            taxes = t.taxes.map { TransactionTaxJson(it.rate.percent, it.taxIncludedTotal.amount, it.tax.amount) },
            payment = when (val p = t.payment) {
                is Payment.Card -> TransactionPaymentJson("card", paymentIntentId = p.paymentIntentId, brand = p.brand, last4 = p.last4)
                is Payment.Cash -> TransactionPaymentJson("cash", receivedYen = p.received.amount, changeYen = p.change.amount)
            },
            note = t.note,
        )
    }
}

@Serializable
private data class TransactionLineJson(
    @SerialName("product_id") val productId: String,
    val name: String,
    @SerialName("unit_price_yen") val unitPriceYen: Long,
    @SerialName("tax_rate_percent") val taxRatePercent: Int,
    val quantity: Int,
)

@Serializable
private data class TransactionTaxJson(
    @SerialName("rate_percent") val ratePercent: Int,
    @SerialName("taxable_yen") val taxableYen: Long,
    @SerialName("tax_yen") val taxYen: Long,
)

@Serializable
private data class TransactionPaymentJson(
    val method: String,
    @SerialName("payment_intent_id") val paymentIntentId: String? = null,
    val brand: String? = null,
    val last4: String? = null,
    @SerialName("received_yen") val receivedYen: Long? = null,
    @SerialName("change_yen") val changeYen: Long? = null,
)
