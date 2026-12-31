package com.kuraft.s700self.data.stripe

import android.content.Context
import com.kuraft.s700self.data.server.ServerClient
import com.kuraft.s700self.domain.reader.CardReader
import com.kuraft.s700self.domain.reader.ReaderState
import com.stripe.stripeterminal.Terminal
import com.stripe.stripeterminal.external.callable.Cancelable
import com.stripe.stripeterminal.external.callable.ReaderCallback
import com.stripe.stripeterminal.external.callable.TerminalListener
import com.stripe.stripeterminal.external.models.ConnectionConfiguration.AppsOnDevicesConnectionConfiguration
import com.stripe.stripeterminal.external.models.ConnectionStatus
import com.stripe.stripeterminal.external.models.DisconnectReason
import com.stripe.stripeterminal.external.models.DiscoveryConfiguration.AppsOnDevicesDiscoveryConfiguration
import com.stripe.stripeterminal.external.models.EasyConnectConfiguration.AppsOnDevicesEasyConnectionConfiguration
import com.stripe.stripeterminal.external.models.Reader
import com.stripe.stripeterminal.external.models.TerminalException
import com.stripe.stripeterminal.external.callable.AppsOnDevicesListener
import com.stripe.stripeterminal.external.models.LocaleConfig
import com.stripe.stripeterminal.log.LogLevel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicInteger

class StripeCardReader(
    context: Context,
    server: ServerClient,
    scope: CoroutineScope,
) : CardReader {
    private val _state = MutableStateFlow<ReaderState>(ReaderState.Disconnected)
    override val state: StateFlow<ReaderState> = _state.asStateFlow()

    private var connection: Cancelable? = null
    private val attempt = AtomicInteger(0)

    private val tokenProvider = ServerConnectionTokenProvider(server, scope)
    private val appContext = context.applicationContext

    init {
        ensureInitialized()
    }

    private fun ensureInitialized(): Boolean {
        if (Terminal.isInitialized()) return true
        return try {
            Terminal.init(
                appContext,
                LogLevel.WARNING,
                tokenProvider,
                object : TerminalListener {
                    override fun onConnectionStatusChange(status: ConnectionStatus) {
                        if (status == ConnectionStatus.NOT_CONNECTED && _state.value is ReaderState.Connected) {
                            _state.value = ReaderState.Disconnected
                        }
                    }
                },
                null,
                LocaleConfig.CardLanguagePreferenceIfAvailable,
            )
            true
        } catch (e: TerminalException) {
            _state.value = ReaderState.Failed(e.errorMessage)
            false
        }
    }

    override suspend fun connect() {
        _state.value = ReaderState.Connecting
        if (!ensureInitialized()) return
        val current = attempt.incrementAndGet()
        connection?.takeUnless { it.isCompleted }?.cancel(NoopCallback)
        connection = Terminal.getInstance().easyConnect(
            AppsOnDevicesEasyConnectionConfiguration(
                AppsOnDevicesDiscoveryConfiguration(),
                AppsOnDevicesConnectionConfiguration(
                    object : AppsOnDevicesListener {
                        override fun onDisconnect(reason: DisconnectReason) {
                            if (attempt.get() != current) return
                            _state.value = ReaderState.Disconnected
                        }
                    },
                ),
            ),
            object : ReaderCallback {
                override fun onSuccess(reader: Reader) {
                    if (attempt.get() != current) return
                    _state.value = ReaderState.Connected
                }

                override fun onFailure(e: TerminalException) {
                    if (attempt.get() != current) return
                    _state.value = ReaderState.Failed(e.errorMessage)
                }
            },
        )
    }
}
