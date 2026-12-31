package com.kuraft.s700self.domain.money

import org.junit.Assert.assertEquals
import org.junit.Test

class TaxRateTest {
    @Test
    fun includedTaxRoundsHalfUp() {
        assertEquals(Yen(10), TaxRate.STANDARD.includedTaxOf(Yen(110)))
        assertEquals(Yen(5), TaxRate.STANDARD.includedTaxOf(Yen(55)))
        assertEquals(Yen(9), TaxRate.STANDARD.includedTaxOf(Yen(99)))
        assertEquals(Yen(9), TaxRate.STANDARD.includedTaxOf(Yen(100)))
        assertEquals(Yen(4), TaxRate.REDUCED.includedTaxOf(Yen(54)))
        assertEquals(Yen(7), TaxRate.REDUCED.includedTaxOf(Yen(100)))
    }

    @Test
    fun roundsAtHalf() {
        assertEquals(Yen(1), TaxRate(1).includedTaxOf(Yen(101)))
        assertEquals(Yen(1), TaxRate(1).includedTaxOf(Yen(51)))
        assertEquals(Yen(0), TaxRate(1).includedTaxOf(Yen(50)))
    }

    @Test
    fun zeroRateHasNoTax() {
        assertEquals(Yen(0), TaxRate(0).includedTaxOf(Yen(1000)))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsOutOfRange() {
        TaxRate(101)
    }
}
