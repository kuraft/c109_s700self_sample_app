package com.kuraft.s700self.data.stripe

import com.kuraft.s700self.domain.money.Yen
import com.kuraft.s700self.domain.refund.CardRefundResult
import com.kuraft.s700self.domain.refund.CardRefunds
import com.stripe.stripeterminal.Terminal
import com.stripe.stripeterminal.external.callable.PaymentIntentCallback
import com.stripe.stripeterminal.external.callable.RefundCallback
import com.stripe.stripeterminal.external.models.ConfirmRefundParameters
import com.stripe.stripeterminal.external.models.PaymentIntent
import com.stripe.stripeterminal.external.models.Refund
import com.stripe.stripeterminal.external.models.TerminalErrorCode
import com.stripe.stripeterminal.external.models.TerminalException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

class StripeCardRefunds : CardRefunds {
    override suspend fun refund(paymentIntentId: String, clientSecret: String, amount: Yen): CardRefundResult {
        val params = ConfirmRefundParameters.Builder(paymentIntentId, clientSecret)
            .setAmount(amount.amount)
            .build()
        return suspendCancellableCoroutine { cont ->
            Terminal.getInstance().confirmRefund(
                params,
                object : RefundCallback {
                    override fun onSuccess(refund: Refund) {
                        if (cont.isActive) cont.resume(refund.toResult())
                    }

                    override fun onFailure(e: TerminalException) {
                        val result = e.refund?.toResult() ?: when (e.errorCode) {
                            TerminalErrorCode.FEATURE_NOT_ENABLED_ON_ACCOUNT -> CardRefundResult.Unavailable
                            else -> CardRefundResult.Unknown(e.errorCode.name)
                        }
                        if (cont.isActive) cont.resume(result)
                    }
                },
            )
        }
    }

    override suspend fun refundedAmount(paymentIntentId: String, clientSecret: String): Yen? {
        val pi = withTimeoutOrNull(RETRIEVE_TIMEOUT_MILLIS) {
            suspendCancellableCoroutine<PaymentIntent?> { cont ->
                Terminal.getInstance().retrievePaymentIntent(
                    clientSecret,
                    object : PaymentIntentCallback {
                        override fun onSuccess(paymentIntent: PaymentIntent) {
                            if (cont.isActive) cont.resume(paymentIntent)
                        }

                        override fun onFailure(e: TerminalException) {
                            if (cont.isActive) cont.resume(null)
                        }
                    },
                )
            }
        }
        return pi?.latestCharge?.takeIf { pi.id == paymentIntentId }?.let { Yen(it.amountRefunded) }
    }

    private fun Refund.toResult(): CardRefundResult = when (status) {
        "succeeded", "pending" -> CardRefundResult.Refunded(id.orEmpty())
        "failed", "canceled" -> CardRefundResult.Failed(failureReason ?: status.orEmpty())
        else -> CardRefundResult.Unknown(status ?: "no status")
    }

    private companion object {
        const val RETRIEVE_TIMEOUT_MILLIS = 15_000L
    }
}
