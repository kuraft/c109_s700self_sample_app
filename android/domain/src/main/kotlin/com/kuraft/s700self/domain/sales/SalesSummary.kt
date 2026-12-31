package com.kuraft.s700self.domain.sales

import com.kuraft.s700self.domain.money.TaxRate
import com.kuraft.s700self.domain.money.Yen
import com.kuraft.s700self.domain.money.sum
import com.kuraft.s700self.domain.transaction.Payment
import com.kuraft.s700self.domain.transaction.Transaction
import com.kuraft.s700self.domain.transaction.TransactionKind
import com.kuraft.s700self.domain.transaction.TransactionRepository
import com.kuraft.s700self.domain.transaction.TransactionStatus
import java.time.Instant

data class Tally(val count: Int, val amount: Yen)

data class SalesSummary(
    val total: Tally,
    val card: Tally,
    val cash: Tally,
    val cardByBrand: Map<String, Tally>,
    val taxes: Map<TaxRate, Yen>,
    val refunded: Tally,
    val deposits: Tally,
    val withdrawals: Tally,
    val incomplete: Tally,
) {
    companion object {
        fun of(transactions: List<Transaction>): SalesSummary {
            val sales = transactions.filter { it.kind == TransactionKind.SALE && it.status == TransactionStatus.COMPLETED }
            val card = sales.filter { it.payment is Payment.Card }
            return SalesSummary(
                total = tally(sales),
                card = tally(card),
                cash = tally(sales.filter { it.payment is Payment.Cash }),
                cardByBrand = card.groupBy { (it.payment as Payment.Card).brand?.lowercase() ?: "" }
                    .mapValues { tally(it.value) }
                    .toSortedMap(),
                taxes = sales.flatMap { it.taxes }.groupBy { it.rate }
                    .mapValues { (_, v) -> v.map { it.tax }.sum() }
                    .toSortedMap(compareByDescending { it }),
                refunded = tally(transactions.filter { it.kind == TransactionKind.SALE && it.status == TransactionStatus.REFUNDED }),
                deposits = tally(transactions.filter { it.kind == TransactionKind.DEPOSIT && it.status == TransactionStatus.COMPLETED }),
                withdrawals = tally(transactions.filter { it.kind == TransactionKind.WITHDRAWAL && it.status == TransactionStatus.COMPLETED }),
                incomplete = tally(transactions.filter { it.status == TransactionStatus.INCOMPLETE }),
            )
        }

        private fun tally(list: List<Transaction>) = Tally(list.size, list.map { it.total }.sum())
    }
}

class SummarizeSales(private val transactions: TransactionRepository) {
    suspend operator fun invoke(from: Instant, until: Instant): SalesSummary =
        SalesSummary.of(transactions.between(from, until))
}
