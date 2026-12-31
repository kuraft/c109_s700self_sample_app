package com.kuraft.s700self.domain.money

@JvmInline
value class TaxRate(val percent: Int) : Comparable<TaxRate> {
    init {
        require(percent in 0..100) { "tax rate out of range: $percent" }
    }

    fun includedTaxOf(taxIncluded: Yen): Yen {
        require(taxIncluded.amount >= 0) { "negative amount: $taxIncluded" }
        val denominator = 100L + percent
        return Yen((taxIncluded.amount * percent * 2 + denominator) / (denominator * 2))
    }

    override fun compareTo(other: TaxRate) = percent.compareTo(other.percent)

    companion object {
        val STANDARD = TaxRate(10)
        val REDUCED = TaxRate(8)
    }
}
