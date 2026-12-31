package com.kuraft.s700self.data.stripe

import com.kuraft.s700self.domain.money.Yen
import com.kuraft.s700self.domain.payment.CardDetails
import com.kuraft.s700self.domain.payment.CardIntent
import com.kuraft.s700self.domain.payment.CardPayments
import com.kuraft.s700self.domain.payment.CardResult
import com.kuraft.s700self.domain.transaction.CardSlip
import com.stripe.stripeterminal.Terminal
import com.stripe.stripeterminal.external.callable.Cancelable
import com.stripe.stripeterminal.external.callable.PaymentIntentCallback
import com.stripe.stripeterminal.external.models.CaptureMethod
import com.stripe.stripeterminal.external.models.CollectPaymentIntentConfiguration
import com.stripe.stripeterminal.external.models.ConfirmPaymentIntentConfiguration
import com.stripe.stripeterminal.external.models.CreateConfiguration
import com.stripe.stripeterminal.external.models.CustomerCancellation
import com.stripe.stripeterminal.external.models.OfflineBehavior
import com.stripe.stripeterminal.external.models.PaymentIntent
import com.stripe.stripeterminal.external.models.PaymentIntentParameters
import com.stripe.stripeterminal.external.models.PaymentIntentStatus
import com.stripe.stripeterminal.external.models.TerminalErrorCode
import com.stripe.stripeterminal.external.models.TerminalException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class StripeCardPayments(private val collectTimeoutMillis: Long = COLLECT_TIMEOUT_MILLIS) : CardPayments {
    private val intents = ConcurrentHashMap<String, PaymentIntent>()

    override suspend fun create(amount: Yen): CardIntent {
        val params = PaymentIntentParameters.Builder()
            .setAmount(amount.amount)
            .setCurrency(CURRENCY)
            .setCaptureMethod(CaptureMethod.AutomaticAsync)
            .build()
        val pi = suspendCancellableCoroutine { cont ->
            Terminal.getInstance().createPaymentIntent(
                params,
                cont.paymentIntentCallback(),
                CreateConfiguration(OfflineBehavior.REQUIRE_ONLINE),
            )
        }
        val id = checkNotNull(pi.id) { "PaymentIntent has no id" }
        val secret = checkNotNull(pi.clientSecret) { "PaymentIntent has no client secret" }
        intents[secret] = pi
        return CardIntent(id, secret, amount)
    }

    override suspend fun process(intent: CardIntent): CardResult {
        val pi = intents[intent.clientSecret] ?: return CardResult.Failed("unknown PaymentIntent")
        val collect = CollectPaymentIntentConfiguration.Builder()
            .setCustomerCancellation(CustomerCancellation.ENABLE_IF_AVAILABLE)
            .build()
        val confirm = ConfirmPaymentIntentConfiguration.Builder().build()
        return try {
            val processed = processWithTimeout(pi, collect, confirm)
            intents[intent.clientSecret] = processed
            processed.toResult(intent)
        } catch (e: TerminalException) {
            e.paymentIntent?.let { intents[intent.clientSecret] = it }
            when {
                e.errorCode in CANCELED -> CardResult.Canceled
                e.errorCode in NOT_CHARGED -> CardResult.Failed(e.errorCode.name)
                e.paymentIntent?.status == PaymentIntentStatus.REQUIRES_PAYMENT_METHOD -> CardResult.Failed(e.errorCode.name)
                else -> CardResult.Unknown(e.errorCode.name)
            }
        }
    }

    override suspend fun retrieve(intent: CardIntent): CardResult = try {
        val pi = withTimeoutOrNull(RETRIEVE_TIMEOUT_MILLIS) {
            suspendCancellableCoroutine { cont ->
                Terminal.getInstance().retrievePaymentIntent(intent.clientSecret, cont.paymentIntentCallback())
            }
        }
        if (pi == null) {
            CardResult.Unknown("retrieve timed out")
        } else {
            intents[intent.clientSecret] = pi
            pi.toResult(intent)
        }
    } catch (e: TerminalException) {
        CardResult.Unknown(e.errorCode.name)
    }

    // Only asks the reader to stop collecting: once the card is read the cancel fails and the result still arrives.
    private suspend fun processWithTimeout(
        pi: PaymentIntent,
        collect: CollectPaymentIntentConfiguration,
        confirm: ConfirmPaymentIntentConfiguration,
    ): PaymentIntent = coroutineScope {
        val cancelable = AtomicReference<Cancelable?>()
        val timer = launch {
            delay(collectTimeoutMillis)
            cancelable.get()?.takeUnless { it.isCompleted }?.cancel(NoopCallback)
        }
        try {
            suspendCancellableCoroutine { cont ->
                val c = Terminal.getInstance().processPaymentIntent(pi, collect, confirm, cont.paymentIntentCallback())
                cancelable.set(c)
                cont.invokeOnCancellation { c.cancel(NoopCallback) }
            }
        } finally {
            timer.cancel()
        }
    }

    private fun PaymentIntent.toResult(intent: CardIntent): CardResult = when (status) {
        PaymentIntentStatus.SUCCEEDED -> {
            intents.remove(intent.clientSecret)
            CardResult.Approved(cardDetails())
        }
        PaymentIntentStatus.REQUIRES_PAYMENT_METHOD -> CardResult.Failed("status $status")
        else -> CardResult.Unknown("status $status")
    }

    override suspend fun cancel(intent: CardIntent) {
        val pi = intents.remove(intent.clientSecret) ?: return
        suspendCancellableCoroutine { cont -> Terminal.getInstance().cancelPaymentIntent(pi, cont.paymentIntentCallback()) }
    }

    private fun PaymentIntent.cardDetails(): CardDetails {
        val charge = latestCharge
        val card = charge?.paymentMethodDetails?.cardPresentDetails
        val r = card?.receiptDetails
        val slip = CardSlip(
            accountType = r?.accountType,
            applicationName = r?.applicationPreferredName,
            aid = r?.dedicatedFileName,
            authorizationCode = r?.authorizationCode ?: charge?.authorizationCode,
            authorizationResponseCode = r?.authorizationResponseCode,
        )
        return CardDetails(brand = card?.brand, last4 = card?.last4, slip = slip)
    }

    private fun kotlinx.coroutines.CancellableContinuation<PaymentIntent>.paymentIntentCallback() =
        object : PaymentIntentCallback {
            override fun onSuccess(paymentIntent: PaymentIntent) {
                if (isActive) resume(paymentIntent)
            }

            override fun onFailure(e: TerminalException) {
                if (isActive) resumeWithException(e)
            }
        }

    private companion object {
        const val CURRENCY = "jpy"
        const val COLLECT_TIMEOUT_MILLIS = 60_000L

        // CANCELED_BY_READER is the customer's cancel button on the reader (SDK 6.0.0+).
        val CANCELED = setOf(TerminalErrorCode.CANCELED, TerminalErrorCode.CANCELED_BY_READER)

        // Errors that end the attempt before the payment is sent to Stripe.
        val NOT_CHARGED = setOf(
            TerminalErrorCode.NOT_CONNECTED_TO_READER,
            TerminalErrorCode.READER_BUSY,
            TerminalErrorCode.CARD_READ_TIMED_OUT,
            TerminalErrorCode.CARD_REMOVED,
            TerminalErrorCode.DECLINED_BY_READER,
            TerminalErrorCode.NOT_CONNECTED_TO_INTERNET_AND_REQUIRE_ONLINE_SET,
        )
        const val RETRIEVE_TIMEOUT_MILLIS = 15_000L
    }
}
