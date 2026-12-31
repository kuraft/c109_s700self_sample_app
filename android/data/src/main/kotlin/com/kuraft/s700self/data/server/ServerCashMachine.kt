package com.kuraft.s700self.data.server

import com.kuraft.s700self.domain.money.Yen
import com.kuraft.s700self.domain.payment.CancelResult
import com.kuraft.s700self.domain.payment.CashMachine
import com.kuraft.s700self.domain.payment.ChangeResult
import com.kuraft.s700self.domain.payment.DepositProgress
import com.kuraft.s700self.domain.payment.SettleResult
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.io.IOException

class ServerCashMachine(private val client: ServerClient) : CashMachine {
    private val json get() = client.json

    override suspend fun beginDeposit() {
        val res = client.call("POST", "v1/cash/deposit", client.jsonBody("{}"))
        if (res.code !in 200..299) throw IOException("begin deposit: HTTP ${res.code}")
    }

    override suspend fun depositProgress(): DepositProgress {
        val res = client.call("GET", "v1/cash/deposit")
        if (res.code !in 200..299) throw IOException("deposit progress: HTTP ${res.code}")
        val p = json.decodeFromString<ProgressBody>(res.body)
        return DepositProgress(p.active, Yen(p.insertedYen), p.fault?.takeIf { it.isNotEmpty() }, p.rejecting)
    }

    override suspend fun settle(total: Yen, idempotencyKey: String): SettleResult {
        val body = json.encodeToString(SettleRequest(total.amount, idempotencyKey))
        val res = client.call("POST", "v1/cash/deposit/settle", client.jsonBody(body), slow = true)
        return when (res.code) {
            200 -> {
                val s = json.decodeFromString<SettlementBody>(res.body)
                SettleResult.Settled(Yen(s.receivedYen), Yen(s.changeYen))
            }
            409 -> SettleResult.Insufficient(Yen(json.decodeFromString<ErrorBody>(res.body).receivedYen))
            502 -> {
                val e = json.decodeFromString<ErrorBody>(res.body)
                if (e.error != "settle_failed") throw IOException("settle: ${e.error}")
                val received = Yen(e.receivedYen)
                SettleResult.Failed(e.stage, received, Yen(maxOf(e.receivedYen - total.amount, 0)))
            }
            else -> throw IOException("settle: HTTP ${res.code}")
        }
    }

    override suspend fun payChange(amount: Yen, idempotencyKey: String): ChangeResult {
        val body = json.encodeToString(ChangeRequest(amount.amount, idempotencyKey))
        val res = client.call("POST", "v1/cash/change", client.jsonBody(body), slow = true)
        if (res.code !in 200..299) throw IOException("pay change: HTTP ${res.code}")
        val d = json.decodeFromString<SettleDispenseBody>(res.body)
        return ChangeResult(Yen(d.actualYen), d.outcome in DISPENSE_OK && !d.discrepancy)
    }

    override suspend fun cancelDeposit(idempotencyKey: String): CancelResult {
        val body = json.encodeToString(CancelRequest(idempotencyKey))
        val res = client.call("POST", "v1/cash/deposit/cancel", client.jsonBody(body), slow = true)
        return when (res.code) {
            200 -> {
                val c = json.decodeFromString<CancellationBody>(res.body)
                val ok = c.dispenses.all { it.outcome in DISPENSE_OK && !it.discrepancy }
                CancelResult.Returned(Yen(c.receivedYen), Yen(c.returnedYen), ok)
            }
            502 -> {
                val e = json.decodeFromString<ErrorBody>(res.body)
                if (e.error != "cancel_failed") throw IOException("cancel: ${e.error}")
                CancelResult.Failed(e.stage, Yen(e.receivedYen), Yen(e.returnedYen))
            }
            else -> throw IOException("cancel: HTTP ${res.code}")
        }
    }

    private companion object {
        val DISPENSE_OK = setOf("ok", "near_empty")
    }
}

@Serializable
private data class ProgressBody(
    val active: Boolean,
    @SerialName("inserted_yen") val insertedYen: Long = 0,
    val fault: String? = null,
    val rejecting: Boolean = false,
)

@Serializable
private data class SettleRequest(
    @SerialName("total_yen") val totalYen: Long,
    @SerialName("idempotency_key") val idempotencyKey: String,
)

@Serializable
private data class ChangeRequest(
    @SerialName("amount_yen") val amountYen: Long,
    @SerialName("idempotency_key") val idempotencyKey: String,
)

@Serializable
private data class SettleDispenseBody(
    val outcome: String,
    @SerialName("actual_yen") val actualYen: Long = 0,
    val discrepancy: Boolean = false,
)

@Serializable
private data class SettlementBody(
    @SerialName("received_yen") val receivedYen: Long,
    @SerialName("change_yen") val changeYen: Long,
)

@Serializable
private data class ErrorBody(
    val error: String,
    val stage: String = "",
    @SerialName("received_yen") val receivedYen: Long = 0,
    @SerialName("returned_yen") val returnedYen: Long = 0,
)

@Serializable
private data class CancelRequest(@SerialName("idempotency_key") val idempotencyKey: String)

@Serializable
private data class CancellationBody(
    @SerialName("received_yen") val receivedYen: Long,
    @SerialName("returned_yen") val returnedYen: Long,
    val dispenses: List<SettleDispenseBody> = emptyList(),
)
