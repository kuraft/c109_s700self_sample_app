package com.kuraft.s700self.app.ui.staff

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.kuraft.s700self.app.R
import com.kuraft.s700self.app.ui.theme.PosButton
import kotlinx.coroutines.launch

@Composable
fun StoreScreen(
    storeName: String,
    registrationNumber: String,
    onSaveStore: (String, String) -> Unit,
    onChangePin: suspend (String, String) -> PinChange,
    onBack: () -> Unit,
) {
    var name by remember(storeName) { mutableStateOf(storeName) }
    var regNo by remember(registrationNumber) { mutableStateOf(registrationNumber) }
    var pin by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var pinResult by remember { mutableStateOf<PinChange?>(null) }
    val scope = rememberCoroutineScope()
    StaffPage(stringResource(R.string.store_and_pin), onBack) {
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text(stringResource(R.string.store_name)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = regNo,
            onValueChange = { v -> regNo = normalizeRegistrationNumber(v) },
            label = { Text(stringResource(R.string.registration_number)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        PosButton(
            onClick = { onSaveStore(name, regNo) },
            enabled = name.isNotBlank() && (regNo.isEmpty() || REGISTRATION_NUMBER.matches(regNo)) &&
                (name != storeName || regNo != registrationNumber),
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        ) { Text(stringResource(R.string.save)) }
        HorizontalDivider()
        listOf(R.string.new_pin to pin, R.string.confirm_pin to confirm).forEachIndexed { i, (label, value) ->
            OutlinedTextField(
                value = value,
                onValueChange = { v ->
                    val digits = v.filter(Char::isDigit).take(8)
                    if (i == 0) pin = digits else confirm = digits
                    pinResult = null
                },
                label = { Text(stringResource(label)) },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        pinResult?.let {
            Text(
                stringResource(
                    when (it) {
                        PinChange.Changed -> R.string.pin_changed
                        PinChange.Invalid -> R.string.pin_invalid
                        PinChange.Mismatch -> R.string.pin_mismatch
                    },
                ),
                color = if (it == PinChange.Changed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            )
        }
        PosButton(
            onClick = {
                scope.launch {
                    pinResult = onChangePin(pin, confirm)
                    if (pinResult == PinChange.Changed) {
                        pin = ""
                        confirm = ""
                    }
                }
            },
            enabled = pin.isNotEmpty() && confirm.isNotEmpty(),
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        ) { Text(stringResource(R.string.change_pin)) }
    }
}

private val REGISTRATION_NUMBER = Regex("T\\d{13}")

private fun normalizeRegistrationNumber(input: String): String {
    val digits = input.filter { it.isDigit() }.take(13)
    return if (digits.isEmpty() && !input.startsWith('T', ignoreCase = true)) "" else "T$digits"
}
