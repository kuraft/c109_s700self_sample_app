package com.kuraft.s700self.data.local

import android.content.Context
import androidx.core.content.edit
import com.kuraft.s700self.domain.settings.SettingsRepository
import com.kuraft.s700self.domain.settings.StoreSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

class PrefsSettingsRepository(context: Context, private val defaultStoreName: String) : SettingsRepository {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(read())

    override fun observe(): StateFlow<StoreSettings> = state

    override suspend fun current(): StoreSettings = state.value

    override suspend fun save(settings: StoreSettings) {
        withContext(Dispatchers.IO + NonCancellable) {
            prefs.edit(commit = true) {
                putString(KEY_STORE_NAME, settings.storeName)
                putString(KEY_PIN_HASH, settings.pinHash)
                putString(KEY_REGISTRATION_NUMBER, settings.registrationNumber)
            }
            state.value = settings
        }
    }

    private fun read() = StoreSettings(
        storeName = prefs.getString(KEY_STORE_NAME, null) ?: defaultStoreName,
        pinHash = prefs.getString(KEY_PIN_HASH, null),
        registrationNumber = prefs.getString(KEY_REGISTRATION_NUMBER, null),
    )

    private companion object {
        const val KEY_STORE_NAME = "store_name"
        const val KEY_PIN_HASH = "pin_hash"
        const val KEY_REGISTRATION_NUMBER = "registration_number"
    }
}
