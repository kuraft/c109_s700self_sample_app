package com.kuraft.s700self.data.stripe

import com.kuraft.s700self.data.server.ServerClient
import com.stripe.stripeterminal.external.callable.ConnectionTokenCallback
import com.stripe.stripeterminal.external.callable.ConnectionTokenProvider
import com.stripe.stripeterminal.external.models.ConnectionTokenException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal class ServerConnectionTokenProvider(
    private val server: ServerClient,
    private val scope: CoroutineScope,
) : ConnectionTokenProvider {
    override fun fetchConnectionToken(callback: ConnectionTokenCallback) {
        scope.launch {
            try {
                callback.onSuccess(server.fetchConnectionToken())
            } catch (e: CancellationException) {
                callback.onFailure(ConnectionTokenException("Connection token fetch cancelled", e))
                throw e
            } catch (e: Exception) {
                callback.onFailure(ConnectionTokenException("Failed to fetch connection token", e))
            }
        }
    }
}
