package com.kuraft.s700self.data.server

import com.kuraft.s700self.domain.cashbox.CashBox
import com.kuraft.s700self.domain.cashbox.CashMachineRefusedException
import com.kuraft.s700self.domain.cashbox.CashBoxStatus
import com.kuraft.s700self.domain.cashbox.CashInventory
import com.kuraft.s700self.domain.cashbox.CollectTarget
import com.kuraft.s700self.domain.cashbox.Dispensed
import com.kuraft.s700self.domain.cashbox.ResetResult
import com.kuraft.s700self.domain.money.Yen
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.io.IOException

class ServerCashBox(private val client: ServerClient) : CashBox {
    private val json get() = client.json

    override suspend fun status(): CashBoxStatus {
        val body = send("GET", "v1/cash/status", null)
        return CashBoxStatus(inventory(body), json.decodeFromString<StatusBody>(body).controlLost)
    }

    override suspend fun takeControl() {
        send("POST", "v1/cash/control", "{}")
    }

    override suspend fun beginSupply() {
        send("POST", "v1/cash/supply", "{}")
    }

    override suspend fun supplyCounts() = counts("GET", "v1/cash/supply")

    override suspend fun endSupply() = counts("POST", "v1/cash/supply/end", "{}", slow = true)

    override suspend fun collect(target: CollectTarget, idempotencyKey: String): Dispensed {
        val body = json.encodeToString(CollectRequest(target.name.lowercase(), idempotencyKey))
        return dispensed(send("POST", "v1/cash/collect", body, slow = true))
    }

    override suspend fun commitDeposit(idempotencyKey: String): Yen {
        val body = json.encodeToString(KeyRequest(idempotencyKey))
        return Yen(json.decodeFromString<Received>(send("POST", "v1/cash/deposit/commit", body, slow = true)).receivedYen)
    }

    override suspend fun withdraw(amount: Yen, idempotencyKey: String): Dispensed {
        val body = json.encodeToString(WithdrawRequest(amount.amount, idempotencyKey))
        val res = client.call("POST", "v1/cash/withdraw", client.jsonBody(body), slow = true)
        if (res.code == 409) throw CashMachineRefusedException("withdraw refused")
        if (res.code !in 200..299) throw IOException("POST v1/cash/withdraw: HTTP ${res.code}")
        return dispensed(res.body)
    }

    override suspend fun reset(idempotencyKey: String): ResetResult {
        val body = json.encodeToString(KeyRequest(idempotencyKey))
        val res = client.call("POST", "v1/cash/reset", client.jsonBody(body), slow = true)
        return when (res.code) {
            200 -> {
                val r = json.decodeFromString<ResetBody>(res.body)
                when (r.kind) {
                    "deposit" -> ResetResult.DepositReturned(Yen(r.receivedYen), Yen(r.returnedYen))
                    "supply" -> ResetResult.SupplyEnded(Yen(r.suppliedYen))
                    "machine" -> ResetResult.MachineReset
                    "idle" -> ResetResult.AlreadyIdle
                    else -> throw IOException("reset: unknown kind ${r.kind}")
                }
            }
            409 -> ResetResult.DepositSessionStuck
            502 -> {
                val r = json.decodeFromString<ResetBody>(res.body)
                if (r.error != "reset_failed") throw IOException("reset: ${r.error}")
                ResetResult.DepositFailed(r.stage, Yen(r.receivedYen), Yen(r.returnedYen))
            }
            else -> throw IOException("reset: HTTP ${res.code}")
        }
    }

    private suspend fun counts(method: String, path: String, body: String? = null, slow: Boolean = false): CashInventory =
        inventory(send(method, path, body, slow))

    private fun inventory(body: String): CashInventory {
        val c = json.decodeFromString<CountsBody>(body)
        return CashInventory(
            c.counts.mapNotNull { (denom, n) -> denom.toIntOrNull()?.let { it to n } }.toMap(),
            Yen(c.totalYen),
        )
    }

    private fun dispensed(body: String): Dispensed {
        val d = json.decodeFromString<DispenseBody>(body)
        return Dispensed(Yen(d.actualYen), d.outcome in DISPENSE_OK && !d.discrepancy)
    }

    private suspend fun send(method: String, path: String, body: String?, slow: Boolean = false): String {
        val res = client.call(method, path, body?.let(client::jsonBody), slow)
        if (res.code !in 200..299) throw IOException("$method $path: HTTP ${res.code}")
        return res.body
    }

    private companion object {
        val DISPENSE_OK = setOf("ok", "near_empty")
    }
}

@Serializable
private data class CountsBody(
    val counts: Map<String, Long> = emptyMap(),
    @SerialName("total_yen") val totalYen: Long = 0,
)

@Serializable
private data class StatusBody(@SerialName("control_lost") val controlLost: Boolean = false)

@Serializable
private data class CollectRequest(val target: String, @SerialName("idempotency_key") val idempotencyKey: String)

@Serializable
private data class KeyRequest(@SerialName("idempotency_key") val idempotencyKey: String)

@Serializable
private data class WithdrawRequest(
    @SerialName("amount_yen") val amountYen: Long,
    @SerialName("idempotency_key") val idempotencyKey: String,
)

@Serializable
private data class Received(@SerialName("received_yen") val receivedYen: Long)

@Serializable
private data class DispenseBody(
    val outcome: String,
    @SerialName("actual_yen") val actualYen: Long = 0,
    val discrepancy: Boolean = false,
)

@Serializable
private data class ResetBody(
    val kind: String = "",
    val error: String = "",
    val stage: String = "",
    @SerialName("received_yen") val receivedYen: Long = 0,
    @SerialName("returned_yen") val returnedYen: Long = 0,
    @SerialName("supplied_yen") val suppliedYen: Long = 0,
)
