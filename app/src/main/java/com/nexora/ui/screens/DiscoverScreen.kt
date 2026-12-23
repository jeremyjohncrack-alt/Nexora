package com.nexora.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.nexora.NexoraApplication
import com.nexora.identity.UserSettings
import com.nexora.transport.ble.BlePermissions
import kotlinx.coroutines.launch

private data class Member(val id: String, val name: String)

/** Keeps this phone's public directory entry in step with the privacy settings. */
@Composable
fun PublishProfile(app: NexoraApplication, settings: UserSettings) {
    val internet by app.online.state.collectAsStateWithLifecycle()
    DisposableEffect(settings, internet) {
        val registration = if (internet == "Internet: ready" && settings.deviceId.isNotEmpty()) {
            val doc = FirebaseFirestore.getInstance().collection("users").document(settings.deviceId)
            val name = if (settings.discoverable && settings.shareUsername) settings.username else ""
            doc.addSnapshotListener { snapshot, _ ->
                if (snapshot != null && snapshot.exists() &&
                    (snapshot.getString("name") != name || snapshot.getBoolean("listed") != settings.discoverable)
                ) {
                    doc.set(mapOf("name" to name, "listed" to settings.discoverable), SetOptions.merge())
                }
            }
        } else null
        onDispose { registration?.remove() }
    }
}

/** Lists internet users, phones found over Bluetooth, and everyone saved earlier. */
@Composable
fun DiscoverScreen(app: NexoraApplication, myId: String, onChat: (String) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var members by remember { mutableStateOf(emptyList<Member>()) }
    var problem by remember { mutableStateOf<String?>(null) }
    val saved by remember { app.database.peerDao().observeAll() }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val nearby by app.discovery.state.collectAsStateWithLifecycle()
    val internet by app.online.state.collectAsStateWithLifecycle()

    val permissions = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { if (BlePermissions.granted(context)) app.discovery.start() }
    LaunchedEffect(Unit) {
        if (BlePermissions.granted(context)) app.discovery.start()
        else permissions.launch(BlePermissions.toRequest())
    }

    DisposableEffect(internet) {
        val registration = FirebaseFirestore.getInstance().collection("users")
            .whereEqualTo("listed", true).limit(100)
            .addSnapshotListener { snapshot, error ->
                problem = if (error != null) "Couldn’t load internet users. Check the Firestore rules." else null
                if (snapshot != null) {
                    members = snapshot.documents.map { Member(it.id, it.getString("name").orEmpty()) }
                }
            }
        onDispose { registration.remove() }
    }

    val blocked = saved.filter { it.blocked }.map { it.peerId }.toSet()
    val nearbyIds = nearby.peers.map { it.peerId }.toSet()
    // Later entries win, so fresher names replace saved ones.
    val names = saved.associate { it.peerId to it.displayName } +
        members.associate { it.id to it.name.ifBlank { "Unnamed user" } } +
        nearby.peers.associate { it.peerId to it.name }
    val shown = names.map { Member(it.key, it.value) }
        .filterNot { it.id == myId || it.id in blocked }
        .sortedWith(compareBy<Member> { it.id !in nearbyIds }.thenBy { it.name.lowercase() })

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Discover", style = MaterialTheme.typography.headlineSmall)
            Text(internet)
            Text(if (nearby.scanning) "Looking for nearby phones" else "Nearby search is off")
            nearby.scanError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (!nearby.scanning) {
                Button(onClick = { permissions.launch(BlePermissions.toRequest()) }) { Text("Find nearby") }
            }
        }
        if (shown.isEmpty()) item { Text("No users to show yet.") }
        items(shown, key = { it.id }) { member ->
            val remember: () -> Unit = {
                app.scope.launch {
                    app.database.peerDao().recordSighting(member.id, member.name, System.currentTimeMillis())
                }
            }
            Card(
                onClick = {
                    remember()
                    onChat(member.id)
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp)) {
                    Text(member.name, style = MaterialTheme.typography.titleMedium)
                    val where = if (member.id in nearbyIds) "Nearby · " else ""
                    Text("${where}ID ends ${member.id.takeLast(4)}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = {
                        app.scope.launch {
                            app.database.peerDao().recordSighting(member.id, member.name, System.currentTimeMillis())
                            app.database.peerDao().setBlocked(member.id, true)
                        }
                    }) { Text("Block") }
                }
            }
        }
    }
}
