package com.kuraft.s700self.domain.payment

import com.kuraft.s700self.domain.money.Yen

interface CashMachine {
    suspend fun beginDeposit()
    suspend fun depositProgress(): DepositProgress
    suspend fun settle(total: Yen, idempotencyKey: String): SettleResult
    suspend fun payChange(amount: Yen, idempotencyKey: String): ChangeResult
    suspend fun cancelDeposit(idempotencyKey: String): CancelResult
}

/** [rejecting]: notes or coins wait at the return slot, which is not a [fault]. */
data class DepositProgress(val active: Boolean, val inserted: Yen, val fault: String?, val rejecting: Boolean = false)

sealed interface SettleResult {
    data class Settled(val received: Yen, val change: Yen) : SettleResult
    data class Insufficient(val received: Yen) : SettleResult
    data class Failed(val stage: String, val received: Yen, val change: Yen) : SettleResult
}

data class ChangeResult(val dispensed: Yen, val ok: Boolean)

sealed interface CancelResult {
    data class Returned(val received: Yen, val returned: Yen, val dispenseOk: Boolean = true) : CancelResult
    data class Failed(val stage: String, val received: Yen, val returned: Yen) : CancelResult
}
