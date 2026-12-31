package com.kuraft.s700self.domain.money

@JvmInline
value class Yen(val amount: Long) : Comparable<Yen> {
    operator fun plus(other: Yen) = Yen(amount + other.amount)
    operator fun minus(other: Yen) = Yen(amount - other.amount)
    operator fun times(quantity: Int) = Yen(amount * quantity)
    override fun compareTo(other: Yen) = amount.compareTo(other.amount)

    companion object {
        val ZERO = Yen(0)
    }
}

fun Iterable<Yen>.sum(): Yen = fold(Yen.ZERO, Yen::plus)
