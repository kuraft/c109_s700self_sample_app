package com.kuraft.s700self.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.kuraft.s700self.domain.money.TaxRate
import com.kuraft.s700self.domain.money.Yen
import com.kuraft.s700self.domain.product.Product
import com.kuraft.s700self.domain.product.ProductId

@Entity(tableName = "products")
internal data class ProductEntity(
    @PrimaryKey val id: String,
    val name: String,
    val priceYen: Long,
    val taxRatePercent: Int,
    val featuredSlot: Int?,
    val sortOrder: Int,
) {
    fun toDomain() = Product(
        id = ProductId(id),
        name = name,
        price = Yen(priceYen),
        taxRate = TaxRate(taxRatePercent),
        featuredSlot = featuredSlot,
        sortOrder = sortOrder,
    )

    companion object {
        fun from(p: Product) = ProductEntity(
            id = p.id.value,
            name = p.name,
            priceYen = p.price.amount,
            taxRatePercent = p.taxRate.percent,
            featuredSlot = p.featuredSlot,
            sortOrder = p.sortOrder,
        )
    }
}
