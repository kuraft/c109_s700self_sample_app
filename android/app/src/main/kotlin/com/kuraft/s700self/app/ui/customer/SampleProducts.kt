package com.kuraft.s700self.app.ui.customer

import com.kuraft.s700self.domain.money.TaxRate
import com.kuraft.s700self.domain.money.Yen
import com.kuraft.s700self.domain.product.Product
import com.kuraft.s700self.domain.product.ProductId

internal object SampleProducts {
    val all = listOf(
        Product(ProductId("sample-1"), "ブレンドコーヒー", Yen(330), TaxRate.STANDARD, 0, 1),
        Product(ProductId("sample-2"), "カフェラテ", Yen(450), TaxRate.STANDARD, 1, 2),
        Product(ProductId("sample-3"), "クロワッサン", Yen(280), TaxRate.REDUCED, 2, 3),
        Product(ProductId("sample-4"), "コーヒー豆 200g", Yen(1620), TaxRate.REDUCED, 3, 4),
        Product(ProductId("sample-5"), "紅茶", Yen(380), TaxRate.STANDARD, null, 5),
        Product(ProductId("sample-6"), "マフィン", Yen(320), TaxRate.REDUCED, null, 6),
    )
}
