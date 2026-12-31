package com.kuraft.s700self.data.server

import com.kuraft.s700self.domain.receipt.Receipt
import com.kuraft.s700self.domain.receipt.ReceiptPayment
import com.kuraft.s700self.domain.receipt.ReceiptPrinter
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.io.IOException

class ServerReceiptPrinter(private val client: ServerClient) : ReceiptPrinter {
    override suspend fun print(receipt: Receipt) {
        val body = client.json.encodeToString(receipt.toBody())
        val res = client.call("POST", "v1/receipts", client.jsonBody(body))
        if (res.code !in 200..299) throw IOException("print receipt: HTTP ${res.code}")
    }

    private fun Receipt.toBody() = ReceiptBody(
        storeName = storeName,
        registrationNumber = registrationNumber,
        time = time,
        transactionId = transactionId,
        lines = lines.map { LineBody(it.name, it.unitPrice, it.quantity, it.amount, it.ratePercent) },
        totalYen = total,
        taxes = taxes.map { TaxBody(it.ratePercent, it.taxable, it.tax) },
        payment = when (val p = payment) {
            is ReceiptPayment.Card -> PaymentBody(
                "card",
                brand = p.brand,
                last4 = p.last4,
                accountType = p.slip?.accountType,
                applicationName = p.slip?.applicationName,
                aid = p.slip?.aid,
                authorizationCode = p.slip?.authorizationCode,
                authorizationResponseCode = p.slip?.authorizationResponseCode,
            )
            is ReceiptPayment.Cash -> PaymentBody("cash", receivedYen = p.received, changeYen = p.change)
        },
        reprint = reprint,
    )
}

@Serializable
private data class ReceiptBody(
    @SerialName("store_name") val storeName: String,
    @SerialName("registration_number") val registrationNumber: String?,
    val time: String,
    @SerialName("transaction_id") val transactionId: String,
    val lines: List<LineBody>,
    @SerialName("total_yen") val totalYen: Long,
    val taxes: List<TaxBody>,
    val payment: PaymentBody,
    val reprint: Boolean,
)

@Serializable
private data class LineBody(
    val name: String,
    @SerialName("unit_price_yen") val unitPriceYen: Long,
    val quantity: Int,
    @SerialName("amount_yen") val amountYen: Long,
    @SerialName("rate_percent") val ratePercent: Int,
)

@Serializable
private data class TaxBody(
    @SerialName("rate_percent") val ratePercent: Int,
    @SerialName("taxable_yen") val taxableYen: Long,
    @SerialName("tax_yen") val taxYen: Long,
)

@Serializable
private data class PaymentBody(
    val method: String,
    val brand: String? = null,
    val last4: String? = null,
    @SerialName("account_type") val accountType: String? = null,
    @SerialName("application_name") val applicationName: String? = null,
    val aid: String? = null,
    @SerialName("authorization_code") val authorizationCode: String? = null,
    @SerialName("authorization_response_code") val authorizationResponseCode: String? = null,
    @SerialName("received_yen") val receivedYen: Long = 0,
    @SerialName("change_yen") val changeYen: Long = 0,
)
