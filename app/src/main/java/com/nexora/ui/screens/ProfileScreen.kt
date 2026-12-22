package com.nexora.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nexora.NexoraApplication
import com.nexora.identity.UserSettings
import com.nexora.transport.ble.PeerPayload
import kotlinx.coroutines.launch

@Composable
fun ProfileScreen(app: NexoraApplication, settings: UserSettings, modifier: Modifier = Modifier) {
    var username by rememberSaveable(settings.username) { mutableStateOf(settings.username) }
    val bytes = username.trim().encodeToByteArray().size
    val tooLong = bytes > PeerPayload.MAX_NAME_BYTES

    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("Your NEXORA profile", style = MaterialTheme.typography.headlineSmall)
        OutlinedTextField(
            value = username,
            onValueChange = { username = it },
            label = { Text("Display username") },
            supportingText = { Text("$bytes / ${PeerPayload.MAX_NAME_BYTES} bytes") },
            isError = tooLong,
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Button(
            onClick = { app.scope.launch { app.settings.setUsername(username) } },
            enabled = username.isNotBlank() && !tooLong && username.trim() != settings.username
        ) {
            Text("Save profile")
        }
        if (settings.username.isNotBlank()) Text("Saved as ${settings.username}")
        Text("Device ID: ${settings.deviceId}", style = MaterialTheme.typography.bodySmall)
        Text(
            "This ID only tells phones apart. It is not yet a verified, cryptographic identity.",
            style = MaterialTheme.typography.bodySmall
        )
    }
}
