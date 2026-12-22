package com.nexora.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexora.NexoraApplication
import com.nexora.transport.ble.BlePermissions
import kotlinx.coroutines.launch

@Composable
fun NearbyScreen(app: NexoraApplication, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val state by app.discovery.state.collectAsStateWithLifecycle()
    val saved by remember { app.database.peerDao().observeAll() }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    var denied by remember { mutableStateOf(false) }

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        denied = !BlePermissions.granted(context)
        if (!denied) app.discovery.start()
    }

    val blockedIds = saved.filter { it.blocked }.map { it.peerId }.toSet()
    val live = state.peers.filterNot { it.peerId in blockedIds }
    val liveIds = live.map { it.peerId }.toSet()
    val earlier = saved.filterNot { it.blocked || it.peerId in liveIds }

    fun block(id: String) {
        app.scope.launch { app.database.peerDao().setBlocked(id, true) }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Nearby NEXORA devices", style = MaterialTheme.typography.headlineSmall)
                if (state.scanning) {
                    OutlinedButton(onClick = { app.discovery.stop() }) { Text("Stop discovery") }
                    Text(
                        if (state.advertising) "Searching. Other NEXORA phones can see you."
                        else "Searching. Other phones cannot see you."
                    )
                } else {
                    Button(onClick = {
                        if (BlePermissions.granted(context)) {
                            denied = false
                            app.discovery.start()
                        } else {
                            launcher.launch(BlePermissions.toRequest())
                        }
                    }) { Text("Start discovery") }
                    Text("Keep this app open on both phones. Discovery finds phones but does not send messages.")
                }
                state.scanError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                state.advertiseError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (denied) {
                    Text("Permission denied. The rest of the app still works.", color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", context.packageName, null)
                            )
                        )
                    }) { Text("Open app settings") }
                }
            }
        }
        if (state.scanning && live.isEmpty()) item { Text("No devices found yet.") }
        items(live, key = { "live-" + it.peerId }) { peer ->
            PeerCard(peer.name, "${peer.peerId.takeLast(4)} · ${peer.rssi} dBm · unverified") { block(peer.peerId) }
        }
        if (earlier.isNotEmpty()) item { Text("Seen earlier", style = MaterialTheme.typography.titleSmall) }
        items(earlier, key = { "saved-" + it.peerId }) { peer ->
            PeerCard(peer.displayName, peer.peerId.takeLast(4)) { block(peer.peerId) }
        }
    }
}

@Composable
private fun PeerCard(name: String, detail: String, onBlock: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp)) {
            Text(name, style = MaterialTheme.typography.titleMedium)
            Text(detail, style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = onBlock) { Text("Block") }
        }
    }
}
