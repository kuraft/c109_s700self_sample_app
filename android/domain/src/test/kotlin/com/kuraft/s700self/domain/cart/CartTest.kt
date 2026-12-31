package com.kuraft.s700self.domain.cart

import com.kuraft.s700self.domain.money.TaxRate
import com.kuraft.s700self.domain.money.Yen
import com.kuraft.s700self.domain.product.Product
import com.kuraft.s700self.domain.product.ProductId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CartTest {
    private fun product(id: String, price: Long, rate: TaxRate = TaxRate.STANDARD) =
        Product(ProductId(id), id, Yen(price), rate, featuredSlot = null, sortOrder = 0)

    private val coffee = product("coffee", 330)
    private val bread = product("bread", 216, TaxRate.REDUCED)

    @Test
    fun addIncrementsQuantity() {
        val cart = Cart().add(coffee).add(coffee).add(bread)
        assertEquals(2, cart.quantityOf(coffee.id))
        assertEquals(3, cart.itemCount)
        assertEquals(Yen(876), cart.total)
    }

    @Test
    fun decrementRemovesLastItem() {
        val cart = Cart().add(coffee).decrement(coffee.id)
        assertTrue(cart.isEmpty)
    }

    @Test
    fun taxIsRoundedPerRateNotPerLine() {
        val a = product("a", 105)
        val b = product("b", 105)
        val cart = Cart().add(a).add(b)
        assertEquals(listOf(TaxSummary(TaxRate.STANDARD, Yen(210), Yen(19))), cart.taxSummaries)
    }

    @Test
    fun taxSummariesAreGroupedByRate() {
        val cart = Cart().add(coffee).add(bread).add(bread)
        assertEquals(
            listOf(
                TaxSummary(TaxRate.STANDARD, Yen(330), Yen(30)),
                TaxSummary(TaxRate.REDUCED, Yen(432), Yen(32)),
            ),
            cart.taxSummaries,
        )
    }

    @Test
    fun refreshDropsDeletedAndUpdatesChangedProducts() {
        val cart = Cart().add(coffee).add(bread)
        val cheaper = coffee.copy(price = Yen(300))
        val refreshed = cart.refresh(listOf(cheaper))
        assertEquals(listOf(CartLine(cheaper, 1)), refreshed.lines)
    }
}
