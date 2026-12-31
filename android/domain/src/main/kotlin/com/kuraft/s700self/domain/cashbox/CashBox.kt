package com.kuraft.s700self.domain.cashbox

import com.kuraft.s700self.domain.money.Yen

interface CashBox {
    suspend fun status(): CashBoxStatus
    suspend fun beginSupply()
    suspend fun supplyCounts(): CashInventory
    suspend fun endSupply(): CashInventory
    suspend fun collect(target: CollectTarget, idempotencyKey: String): Dispensed
    suspend fun commitDeposit(idempotencyKey: String): Yen
    suspend fun withdraw(amount: Yen, idempotencyKey: String): Dispensed
    suspend fun reset(idempotencyKey: String): ResetResult

    /** Takes the cash machine back from another client that holds it. */
    suspend fun takeControl()
}

data class CashBoxStatus(val inventory: CashInventory, val controlLost: Boolean)

data class CashInventory(val counts: Map<Int, Long>, val total: Yen)

data class Dispensed(val amount: Yen, val ok: Boolean)

/** The cash machine certainly did not act on the request. */
class CashMachineRefusedException(message: String) : Exception(message)

enum class CollectTarget { ALL, REMAINDER }

sealed interface ResetResult {
    data class DepositReturned(val received: Yen, val returned: Yen) : ResetResult
    data class SupplyEnded(val supplied: Yen) : ResetResult
    data object MachineReset : ResetResult
    data object AlreadyIdle : ResetResult
    data class DepositFailed(val stage: String, val received: Yen, val returned: Yen) : ResetResult

    /** The cash machine service still holds a deposit the machine no longer has; only restarting that service clears it. */
    data object DepositSessionStuck : ResetResult
}
