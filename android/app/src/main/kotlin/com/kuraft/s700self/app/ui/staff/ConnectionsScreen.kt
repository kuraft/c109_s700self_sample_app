package com.kuraft.s700self.app.ui.staff

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.kuraft.s700self.app.R
import com.kuraft.s700self.app.ui.theme.PosButton
import com.kuraft.s700self.domain.connection.FoundServer
import com.kuraft.s700self.domain.connection.PaperWidth
import com.kuraft.s700self.domain.connection.ServerAddress

@Composable
fun ConnectionsScreen(
    server: ServerAddress?,
    state: ConnectionsUiState,
    onSelectServer: (FoundServer) -> Unit,
    onEnterServer: (String, String, (Boolean) -> Unit) -> Unit,
    onFindPrinters: () -> Unit,
    onSelectPrinter: (String) -> Unit,
    onSelectPaperWidth: (PaperWidth) -> Unit,
    onBack: () -> Unit,
) {
    StaffPage(stringResource(R.string.connections), onBack) {
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.register_server), style = MaterialTheme.typography.titleMedium)
            ServerEntry(server, state, onSelectServer, onEnterServer)

            HorizontalDivider()

            Text(stringResource(R.string.receipt_printer), style = MaterialTheme.typography.titleMedium)
            PrinterEntry(state, onFindPrinters, onSelectPrinter)
            PaperWidthEntry(state, onSelectPaperWidth)
        }
    }
}

@Composable
private fun ServerEntry(
    server: ServerAddress?,
    state: ConnectionsUiState,
    onSelect: (FoundServer) -> Unit,
    onEnter: (String, String, (Boolean) -> Unit) -> Unit,
) {
    var host by remember(server) { mutableStateOf(server?.host.orEmpty()) }
    var port by remember(server) { mutableStateOf(server?.port?.toString() ?: DEFAULT_SERVER_PORT) }
    var invalid by remember { mutableStateOf(false) }
    val status = when {
        state.serverSearchFailed -> R.string.search_failed
        state.foundServers.isEmpty() -> R.string.searching
        else -> null
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AddressField(
            value = host,
            onValueChange = { host = it; invalid = false },
            candidates = state.foundServers.map { Candidate("${it.name}  ${it.host}:${it.port}") { onSelect(it) } },
            status = status,
            invalid = invalid,
            failed = state.serverSearchFailed,
            note = server?.name?.takeIf { server.host == host },
            modifier = Modifier.weight(2f),
        )
        OutlinedTextField(
            value = port,
            onValueChange = { v -> port = v.filter(Char::isDigit).take(5); invalid = false },
            label = { Text(stringResource(R.string.port)) },
            singleLine = true,
            isError = invalid,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.weight(1f),
        )
    }
    PosButton(
        onClick = { onEnter(host, port) { ok -> invalid = !ok } },
        enabled = host.isNotEmpty() && port.isNotEmpty() && (host != server?.host || port != server.port.toString()),
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
    ) { Text(stringResource(R.string.save)) }
}

@Composable
private fun PrinterEntry(state: ConnectionsUiState, onFind: () -> Unit, onSelect: (String) -> Unit) {
    var address by remember(state.printer) { mutableStateOf(state.printer.orEmpty()) }
    val status = when {
        state.printerSearching -> R.string.searching
        state.printerSearchFailed -> R.string.search_failed
        state.foundPrinters.isEmpty() -> R.string.not_found
        else -> null
    }
    AddressField(
        value = address,
        onValueChange = { address = it },
        candidates = state.foundPrinters.map { p ->
            Candidate("${p.name}  ${p.address}", enabled = !state.printerBusy) { onSelect(p.address) }
        },
        status = status,
        failed = state.printerSearchFailed,
        onRetry = onFind.takeUnless { state.printerSearching },
        modifier = Modifier.fillMaxWidth(),
    )
    if (state.printerFailed) {
        Text(stringResource(R.string.printer_failed), color = MaterialTheme.colorScheme.error)
    }
    PosButton(
        onClick = { onSelect(address) },
        enabled = !state.printerBusy && address.isNotEmpty() && address != state.printer,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
    ) { Text(stringResource(R.string.save)) }
}

@Composable
private fun PaperWidthEntry(state: ConnectionsUiState, onSelect: (PaperWidth) -> Unit) {
    Text(stringResource(R.string.paper_width), style = MaterialTheme.typography.titleSmall)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        PaperWidth.entries.forEach { w ->
            FilterChip(
                selected = state.paperWidth == w,
                onClick = { if (state.paperWidth != w) onSelect(w) },
                // An older server reads {"paper_width_mm"} as {"addr":""} and drops the printer.
                enabled = !state.printerBusy && state.paperWidth != null,
                label = { Text(stringResource(R.string.paper_width_mm, w.mm)) },
            )
        }
    }
}

private class Candidate(val label: String, val enabled: Boolean = true, val onPick: () -> Unit)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddressField(
    value: String,
    onValueChange: (String) -> Unit,
    candidates: List<Candidate>,
    @StringRes status: Int?,
    modifier: Modifier = Modifier,
    invalid: Boolean = false,
    failed: Boolean = false,
    note: String? = null,
    onRetry: (() -> Unit)? = null,
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }, modifier = modifier) {
        OutlinedTextField(
            value = value,
            onValueChange = { onValueChange(it.trim()) },
            label = { Text(stringResource(R.string.host_address)) },
            singleLine = true,
            isError = invalid,
            supportingText = when {
                failed -> { { Text(stringResource(R.string.search_failed)) } }
                note != null -> { { Text(note) } }
                else -> null
            },
            trailingIcon = {
                ExposedDropdownMenuDefaults.TrailingIcon(
                    expanded = expanded,
                    modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.SecondaryEditable),
                )
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            candidates.forEach { c ->
                DropdownMenuItem(
                    text = { Text(c.label) },
                    onClick = { expanded = false; c.onPick() },
                    enabled = c.enabled,
                )
            }
            status?.let {
                DropdownMenuItem(
                    text = { Text(stringResource(it), color = MaterialTheme.colorScheme.onSurfaceVariant) },
                    onClick = {},
                    enabled = false,
                )
            }
            onRetry?.let {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.search_again)) },
                    onClick = { expanded = false; it() },
                )
            }
        }
    }
}

private const val DEFAULT_SERVER_PORT = "8000"
