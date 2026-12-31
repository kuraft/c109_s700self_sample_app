package com.kuraft.s700self.domain.settings

import kotlinx.coroutines.flow.Flow

data class StoreSettings(val storeName: String, val pinHash: String?, val registrationNumber: String? = null)

interface SettingsRepository {
    fun observe(): Flow<StoreSettings>
    suspend fun current(): StoreSettings
    suspend fun save(settings: StoreSettings)
}
