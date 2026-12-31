package com.kuraft.s700self.domain.product

import com.kuraft.s700self.domain.money.TaxRate
import com.kuraft.s700self.domain.money.Yen
import org.junit.Assert.assertEquals
import org.junit.Test

class CatalogTest {
    private fun product(id: String, order: Int, slot: Int?) =
        Product(ProductId(id), id, Yen(100), TaxRate.STANDARD, slot, order)

    @Test
    fun featuredFollowSlotsNotListOrder() {
        val products = listOf(product("a", 0, 2), product("b", 1, null), product("c", 2, 0), product("d", 3, 1))
        val catalog = Catalog.of(products)
        assertEquals(listOf("c", "d", "a"), catalog.featured.map { it.id.value })
        assertEquals(listOf("a", "b", "c", "d"), catalog.all.map { it.id.value })
    }

    @Test
    fun emptySlotsAreClosedUp() {
        val catalog = Catalog.of(listOf(product("a", 0, 3), product("b", 1, 1)))
        assertEquals(listOf("b", "a"), catalog.featured.map { it.id.value })
    }

    @Test
    fun threeRecommendationsPutTheFirstOneWideOnTop() {
        val ids = { rows: List<List<Product>> -> rows.map { row -> row.map { it.id.value } } }
        val three = Catalog.of(listOf(product("a", 0, 0), product("b", 1, 1), product("c", 2, 2)))
        assertEquals(listOf(listOf("a"), listOf("b", "c")), ids(three.featuredRows))
        val four = Catalog.of((0..3).map { product("p$it", it, it) })
        assertEquals(listOf(listOf("p0", "p1"), listOf("p2", "p3")), ids(four.featuredRows))
    }

    @Test
    fun layoutFollowsTheCount() {
        assertEquals(FeaturedLayout.WideTop3, FeaturedLayout.forCount(3))
        assertEquals(FeaturedLayout.Grid2x2, FeaturedLayout.forCount(4))
        assertEquals(listOf(listOf(1)), FeaturedLayout.rowsOf(listOf(1)))
        assertEquals(listOf(listOf(1, 2)), FeaturedLayout.rowsOf(listOf(1, 2)))
        assertEquals(emptyList<List<Int>>(), FeaturedLayout.rowsOf(emptyList<Int>()))
    }
}
