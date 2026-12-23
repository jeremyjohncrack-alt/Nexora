package com.nexora.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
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
        Icon(
            Icons.Default.AccountCircle,
            contentDescription = null,
            modifier = Modifier.size(112.dp),
            tint = MaterialTheme.colorScheme.primary
        )
        Text("Your NEXSOREX profile", style = MaterialTheme.typography.headlineSmall)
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
            enabled = username.isNotBlank() && !tooLong && username.trim() != settings.username,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Save profile")
        }
        if (settings.username.isNotBlank()) Text("Saved as ${settings.username}")
        Text("Device ID: ${settings.deviceId}", style = MaterialTheme.typography.bodySmall)
        Card(Modifier.fillMaxWidth()) {
            Text(
                "This ID only tells phones apart. It is not yet a verified, cryptographic identity.",
                Modifier.padding(16.dp),
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}
