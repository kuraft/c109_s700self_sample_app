package com.kuraft.s700self.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.kuraft.s700self.domain.cart.TaxSummary
import com.kuraft.s700self.domain.money.TaxRate
import com.kuraft.s700self.domain.money.Yen
import com.kuraft.s700self.domain.product.ProductId
import com.kuraft.s700self.domain.transaction.CardSlip
import com.kuraft.s700self.domain.transaction.Payment
import com.kuraft.s700self.domain.transaction.Transaction
import com.kuraft.s700self.domain.transaction.TransactionId
import com.kuraft.s700self.domain.transaction.TransactionKind
import com.kuraft.s700self.domain.transaction.TransactionLine
import com.kuraft.s700self.domain.transaction.TransactionStatus
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Instant

@Entity(tableName = "transactions", indices = [Index("createdAtMillis")])
internal data class TransactionEntity(
    @PrimaryKey val id: String,
    val createdAtMillis: Long,
    val kind: String,
    val status: String,
    val totalYen: Long,
    val linesJson: String,
    val taxesJson: String,
    val paymentMethod: String,
    val cardPaymentIntentId: String?,
    val cardClientSecret: String?,
    val cardBrand: String?,
    val cardLast4: String?,
    val cardAccountType: String? = null,
    val cardApplicationName: String? = null,
    val cardAid: String? = null,
    val cardAuthorizationCode: String? = null,
    val cardAuthorizationResponseCode: String? = null,
    val cashReceivedYen: Long?,
    val cashChangeYen: Long?,
    val note: String?,
    @ColumnInfo(defaultValue = "0") val refundAttempts: Int = 0,
) {
    fun toDomain() = Transaction(
        id = TransactionId(id),
        createdAt = Instant.ofEpochMilli(createdAtMillis),
        kind = TransactionKind.valueOf(kind),
        lines = json.decodeFromString<List<LineJson>>(linesJson).map {
            TransactionLine(ProductId(it.productId), it.name, Yen(it.unitPriceYen), TaxRate(it.taxRatePercent), it.quantity)
        },
        total = Yen(totalYen),
        taxes = json.decodeFromString<List<TaxJson>>(taxesJson).map {
            TaxSummary(TaxRate(it.ratePercent), Yen(it.taxIncludedTotalYen), Yen(it.taxYen))
        },
        payment = when (paymentMethod) {
            CARD -> Payment.Card(checkNotNull(cardPaymentIntentId), checkNotNull(cardClientSecret), cardBrand, cardLast4, cardSlip())
            CASH -> Payment.Cash(Yen(checkNotNull(cashReceivedYen)), Yen(checkNotNull(cashChangeYen)))
            else -> error("unknown payment method: $paymentMethod")
        },
        status = TransactionStatus.valueOf(status),
        note = note,
        refundAttempts = refundAttempts,
    )

    private fun cardSlip(): CardSlip? {
        val slip = CardSlip(cardAccountType, cardApplicationName, cardAid, cardAuthorizationCode, cardAuthorizationResponseCode)
        return slip.takeUnless { it == EMPTY_SLIP }
    }

    companion object {
        private val EMPTY_SLIP = CardSlip(null, null, null, null, null)
        private const val CARD = "card"
        private const val CASH = "cash"
        private val json = Json { ignoreUnknownKeys = true }

        fun from(t: Transaction): TransactionEntity {
            val card = t.payment as? Payment.Card
            val cash = t.payment as? Payment.Cash
            return TransactionEntity(
                id = t.id.value,
                createdAtMillis = t.createdAt.toEpochMilli(),
                kind = t.kind.name,
                status = t.status.name,
                totalYen = t.total.amount,
                linesJson = json.encodeToString(
                    t.lines.map { LineJson(it.productId.value, it.name, it.unitPrice.amount, it.taxRate.percent, it.quantity) },
                ),
                taxesJson = json.encodeToString(
                    t.taxes.map { TaxJson(it.rate.percent, it.taxIncludedTotal.amount, it.tax.amount) },
                ),
                paymentMethod = if (card != null) CARD else CASH,
                cardPaymentIntentId = card?.paymentIntentId,
                cardClientSecret = card?.clientSecret,
                cardBrand = card?.brand,
                cardLast4 = card?.last4,
                cardAccountType = card?.slip?.accountType,
                cardApplicationName = card?.slip?.applicationName,
                cardAid = card?.slip?.aid,
                cardAuthorizationCode = card?.slip?.authorizationCode,
                cardAuthorizationResponseCode = card?.slip?.authorizationResponseCode,
                cashReceivedYen = cash?.received?.amount,
                cashChangeYen = cash?.change?.amount,
                note = t.note,
                refundAttempts = t.refundAttempts,
            )
        }
    }
}

@Serializable
private data class LineJson(
    val productId: String,
    val name: String,
    val unitPriceYen: Long,
    val taxRatePercent: Int,
    val quantity: Int,
)

@Serializable
private data class TaxJson(val ratePercent: Int, val taxIncludedTotalYen: Long, val taxYen: Long)
