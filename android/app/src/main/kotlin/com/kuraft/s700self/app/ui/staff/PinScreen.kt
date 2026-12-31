package com.kuraft.s700self.app.ui.staff

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.kuraft.s700self.app.R
import com.kuraft.s700self.app.ui.theme.PosButton
import com.kuraft.s700self.app.ui.theme.PosButtonKind

private const val MAX_PIN_LENGTH = 8

@Composable
fun PinScreen(error: Boolean, onSubmit: (String) -> Unit, onCancel: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    StaffPage(stringResource(R.string.enter_pin), onCancel) {
        Text(
            "●".repeat(pin.length).ifEmpty { " " },
            style = MaterialTheme.typography.headlineLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        if (error) {
            Text(
                stringResource(R.string.wrong_pin),
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("C", "0", "OK")).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { key ->
                    val modifier = Modifier.weight(1f).heightIn(min = 72.dp)
                    val onClick = {
                        when (key) {
                            "C" -> pin = ""
                            "OK" -> {
                                onSubmit(pin)
                                pin = ""
                            }
                            else -> if (pin.length < MAX_PIN_LENGTH) pin += key
                        }
                    }
                    if (key == "OK") {
                        PosButton(onClick = onClick, enabled = pin.isNotEmpty(), modifier = modifier) {
                            Text(key, style = MaterialTheme.typography.titleLarge)
                        }
                    } else {
                        PosButton(onClick = onClick, modifier = modifier, kind = if (key == "C") PosButtonKind.Cancel else PosButtonKind.Key) {
                            Text(key, style = MaterialTheme.typography.titleLarge)
                        }
                    }
                }
            }
        }
    }
}
