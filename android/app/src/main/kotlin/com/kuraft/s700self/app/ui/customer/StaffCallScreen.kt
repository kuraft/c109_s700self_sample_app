package com.kuraft.s700self.app.ui.customer

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.kuraft.s700self.app.R
import com.kuraft.s700self.app.ui.staffEntry
import com.kuraft.s700self.app.ui.theme.PosColors
import com.kuraft.s700self.app.ui.theme.S700SelfTheme

@Composable
fun StaffCallScreen(onStaffEntry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().staffEntry(onStaffEntry),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            stringResource(R.string.call_staff),
            style = MaterialTheme.typography.headlineSmall,
            color = PosColors.WarningOnSubtle,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .padding(24.dp)
                .fillMaxWidth()
                .background(PosColors.WarningSubtle, MaterialTheme.shapes.medium)
                .border(1.dp, PosColors.Warning, MaterialTheme.shapes.medium)
                .padding(horizontal = 16.dp, vertical = 32.dp),
        )
    }
}

@Preview(widthDp = 360, heightDp = 640)
@Composable
private fun StaffCallScreenPreview() {
    S700SelfTheme { StaffCallScreen {} }
}
