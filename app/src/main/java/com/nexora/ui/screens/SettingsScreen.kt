package com.nexora.ui.screens

import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexora.NexoraApplication
import com.nexora.identity.ThemeMode
import com.nexora.identity.UserSettings
import com.nexora.transport.ble.BlePermissions
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(app: NexoraApplication, settings: UserSettings, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val peers by remember { app.database.peerDao().observeAll() }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val blocked = peers.filter { it.blocked }
    var confirmClear by remember { mutableStateOf(false) }

    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineSmall)

        Section("Appearance")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ThemeMode.entries.forEach { mode ->
                FilterChip(
                    selected = settings.themeMode == mode,
                    onClick = { app.scope.launch { app.settings.setThemeMode(mode) } },
                    label = { Text(mode.name.lowercase().replaceFirstChar { it.uppercase() }) }
                )
            }
        }

        Section("Privacy")
        SwitchRow("Discoverable", "Let nearby phones see you while discovery is on", settings.discoverable) {
            app.scope.launch { app.settings.setDiscoverable(it) }
        }
        SwitchRow("Share username", "Include your name in the Bluetooth broadcast", settings.shareUsername) {
            app.scope.launch { app.settings.setShareUsername(it) }
        }
        SwitchRow("Relay messages", "Not available until messaging and encryption exist", false, enabled = false) {}

        Section("Blocked peers")
        if (blocked.isEmpty()) Text("None")
        blocked.forEach { peer ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("${peer.displayName} · ${peer.peerId.takeLast(4)}", Modifier.weight(1f))
                TextButton(onClick = {
                    app.scope.launch { app.database.peerDao().setBlocked(peer.peerId, false) }
                }) { Text("Unblock") }
            }
        }

        Section("Diagnostics")
        val pm = context.packageManager
        fun yesNo(value: Boolean) = if (value) "Yes" else "No"
        Text(
            listOf(
                "Phone: ${Build.MANUFACTURER} ${Build.MODEL}",
                "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
                "BLE: ${yesNo(pm.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE))}",
                "Wi-Fi Direct: ${yesNo(pm.hasSystemFeature(PackageManager.FEATURE_WIFI_DIRECT))}",
                "Wi-Fi Aware: ${yesNo(pm.hasSystemFeature(PackageManager.FEATURE_WIFI_AWARE))}",
                "Nearby permission: ${yesNo(BlePermissions.granted(context))}"
            ).joinToString("\n"),
            style = MaterialTheme.typography.bodySmall
        )

        HorizontalDivider()
        OutlinedButton(onClick = { confirmClear = true }) { Text("Clear local data") }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear local data?") },
            text = { Text("This deletes your profile, settings, chats, saved and blocked peers, and creates a new device ID.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    app.scope.launch { app.clearLocalData() }
                }) { Text("Clear") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun Section(title: String) {
    HorizontalDivider()
    Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun SwitchRow(
    title: String,
    detail: String,
    checked: Boolean,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title)
            Text(detail, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}
