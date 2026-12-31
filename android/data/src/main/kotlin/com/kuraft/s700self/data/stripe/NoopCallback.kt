package com.kuraft.s700self.data.stripe

import com.stripe.stripeterminal.external.callable.Callback
import com.stripe.stripeterminal.external.models.TerminalException

internal object NoopCallback : Callback {
    override fun onSuccess() = Unit
    override fun onFailure(e: TerminalException) = Unit
}
