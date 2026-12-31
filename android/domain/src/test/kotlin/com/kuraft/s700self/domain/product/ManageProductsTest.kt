package com.kuraft.s700self.domain.product

import com.kuraft.s700self.domain.money.TaxRate
import com.kuraft.s700self.domain.money.Yen
import com.kuraft.s700self.domain.testing.FakeProducts
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class ManageProductsTest {
    private val repo = FakeProducts()
    private var next = 0
    private val manage = ManageProducts(repo) { ProductId("p${next++}") }

    @Test
    fun addAppendsToEnd() = runTest {
        manage.add(" コーヒー ", Yen(300), TaxRate.REDUCED)
        val tea = manage.add("お茶", Yen(150), TaxRate.REDUCED)
        assertEquals(1, tea.sortOrder)
        assertEquals("コーヒー", repo.flow.value.first { it.id == ProductId("p0") }.name)
    }

    @Test
    fun arrangeSetsOrderAndSlots() = runTest {
        val a = manage.add("A", Yen(100), TaxRate.STANDARD)
        val b = manage.add("B", Yen(100), TaxRate.STANDARD)
        val c = manage.add("C", Yen(100), TaxRate.STANDARD)
        manage.arrange(listOf(b.id, a.id, c.id), listOf(c.id, null, a.id))
        val catalog = Catalog.of(repo.flow.value)
        assertEquals(listOf("B", "A", "C"), catalog.all.map { it.name })
        assertEquals(listOf("C", "A"), catalog.featured.map { it.name })
        assertEquals(2, repo.flow.value.first { it.id == a.id }.featuredSlot)
        assertEquals(null, repo.flow.value.first { it.id == b.id }.featuredSlot)
    }

    @Test
    fun productAddedMeanwhileStaysAtTheEnd() = runTest {
        val a = manage.add("A", Yen(100), TaxRate.STANDARD)
        val b = manage.add("B", Yen(100), TaxRate.STANDARD)
        manage.add("C", Yen(100), TaxRate.STANDARD)
        manage.arrange(listOf(b.id, a.id), listOf(a.id))
        assertEquals(listOf("B", "A", "C"), Catalog.of(repo.flow.value).all.map { it.name })
    }

    @Test(expected = IllegalArgumentException::class)
    fun tooManySlotsIsRejected() = runTest {
        val ids = (1..5).map { manage.add("P$it", Yen(100), TaxRate.STANDARD).id }
        manage.arrange(ids, ids)
    }

    @Test(expected = IllegalArgumentException::class)
    fun sameProductInTwoSlotsIsRejected() = runTest {
        val a = manage.add("A", Yen(100), TaxRate.STANDARD)
        manage.arrange(listOf(a.id), listOf(a.id, a.id))
    }
}
