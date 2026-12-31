package com.kuraft.s700self.domain.payment

import com.kuraft.s700self.domain.money.Yen
import com.kuraft.s700self.domain.transaction.CardSlip

interface CardPayments {
    suspend fun create(amount: Yen): CardIntent
    suspend fun process(intent: CardIntent): CardResult

    /** Asks Stripe for the intent's current state: [CardResult.Unknown] while it is not settled either way. */
    suspend fun retrieve(intent: CardIntent): CardResult
    suspend fun cancel(intent: CardIntent)
}

data class CardIntent(val paymentIntentId: String, val clientSecret: String, val amount: Yen)

sealed interface CardResult {
    data class Approved(val card: CardDetails) : CardResult

    /** Not charged; the intent can take another card. */
    data class Failed(val reason: String) : CardResult
    data object Canceled : CardResult
    data class Unknown(val reason: String) : CardResult
}

data class CardDetails(val brand: String?, val last4: String?, val slip: CardSlip? = null)
