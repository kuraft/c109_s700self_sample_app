package com.kuraft.s700self.app.ui.customer

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import com.kuraft.s700self.app.R
import com.kuraft.s700self.app.ui.theme.S700SelfTheme

@Composable
fun CompleteScreen(onDone: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().clickable(onClick = onDone),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(stringResource(R.string.thank_you), style = MaterialTheme.typography.headlineLarge)
    }
}

@Composable
fun ProcessingScreen() {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(stringResource(R.string.processing), style = MaterialTheme.typography.headlineMedium)
    }
}

@Preview(widthDp = 360, heightDp = 640)
@Composable
private fun CompleteScreenPreview() {
    S700SelfTheme { CompleteScreen {} }
}
