package com.kuraft.s700self.domain.staff

import com.kuraft.s700self.domain.settings.SettingsRepository
import java.security.MessageDigest

class StaffPin(private val settings: SettingsRepository) {
    suspend fun verify(pin: String): Boolean {
        val stored = settings.current().pinHash ?: hash(DEFAULT_PIN)
        return MessageDigest.isEqual(hash(pin).toByteArray(), stored.toByteArray())
    }

    suspend fun change(newPin: String) {
        require(isValid(newPin)) { "invalid pin" }
        settings.save(settings.current().copy(pinHash = hash(newPin)))
    }

    companion object {
        const val DEFAULT_PIN = "0000"
        private val DIGITS = Regex("[0-9]{4,8}")

        fun isValid(pin: String) = DIGITS.matches(pin)

        internal fun hash(pin: String): String =
            MessageDigest.getInstance("SHA-256").digest("s700self:$pin".toByteArray())
                .joinToString("") { "%02x".format(it) }
    }
}
