package com.nexora.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexora.NexoraApplication
import com.nexora.messaging.MessageStatus
import com.nexora.ui.components.MessageDeliveryStatus
import com.nexora.ui.components.NetworkIndicator
import com.nexora.ui.components.NetworkState
import kotlinx.coroutines.launch

@Composable
fun ChatsScreen(
    app: NexoraApplication,
    modifier: Modifier = Modifier,
    startWith: String? = null,
    onStarted: () -> Unit = {}
) {
    val link by app.link.state.collectAsStateWithLifecycle()
    val internet by app.online.state.collectAsStateWithLifecycle()
    val settings by app.settings.settings.collectAsStateWithLifecycle(initialValue = null)
    val messages by remember { app.database.messageDao().observeAll() }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val peers by remember { app.database.peerDao().observeAll() }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    var newId by rememberSaveable { mutableStateOf("") }
    fun nameOf(id: String) = peers.firstOrNull { it.peerId == id }?.displayName ?: "Unknown"

    LaunchedEffect(startWith) {
        if (startWith != null) {
            openId = startWith
            onStarted()
        }
    }

    val permissions = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { if (app.link.hasPermission()) app.link.findPhones() }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33) notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        app.online.connect()
    }

    val open = openId
    if (open == null) {
        LazyColumn(
            modifier = modifier.fillMaxSize(),
            contentPadding = PaddingValues(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        NetworkIndicator(
                            state = if (link.peerId != null) NetworkState.CONNECTED else NetworkState.DISCONNECTED,
                            detail = link.status
                        )
                        Text(internet)
                        SelectionContainer { Text("My ID: ${settings?.deviceId.orEmpty()}") }
                    }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = {
                        permissions.launch(app.link.requiredPermissions())
                    }) { Text("Find phones") }
                    OutlinedButton(onClick = { app.link.disconnect() }) { Text("Disconnect") }
                }
            }
            if (link.peerId == null) {
                items(link.phones, key = { "phone-" + it.deviceAddress }) { phone ->
                    OutlinedButton(onClick = { app.link.connect(phone) }, modifier = Modifier.fillMaxWidth()) {
                        Text("Connect to ${phone.deviceName}")
                    }
                }
            }
            item {
                val id = newId.trim().lowercase()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newId,
                        onValueChange = { newId = it.take(16) },
                        label = { Text("Friend’s ID") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = {
                            app.scope.launch {
                                if (peers.none { it.peerId == id }) {
                                    app.database.peerDao().recordSighting(
                                        id, "Contact ${id.takeLast(4)}", System.currentTimeMillis()
                                    )
                                }
                            }
                            newId = ""
                            openId = id
                        },
                        enabled = id.matches(Regex("[0-9a-f]{16}")) && id != settings?.deviceId
                    ) { Text("Chat") }
                }
            }
            item { Text("Conversations", style = MaterialTheme.typography.titleLarge) }
            val ids = (listOfNotNull(link.peerId) + messages.asReversed().map { it.peerId }).distinct()
            if (ids.isEmpty()) item {
                Card(Modifier.fillMaxWidth()) {
                    Text("Pick someone in Discover or enter a friend’s ID to start a chat.", Modifier.padding(24.dp))
                }
            }
            items(ids, key = { "chat-" + it }) { id ->
                Card(onClick = { openId = id }, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text(nameOf(id), style = MaterialTheme.typography.titleMedium)
                        Text(messages.lastOrNull { it.peerId == id }?.text ?: "No messages yet", maxLines = 1)
                    }
                }
            }
        }
    } else {
        BackHandler { openId = null }
        DisposableEffect(open) {
            app.link.setOpenChat(open)
            app.online.openPeerId = open
            onDispose {
                app.link.setOpenChat(null)
                app.online.openPeerId = null
            }
        }
        val chat = messages.filter { it.peerId == open }
        val unread = chat.filter { !it.outgoing && it.status != MessageStatus.READ.name }
        // Only mark as read while the screen is actually showing.
        var resumed by remember { mutableStateOf(false) }
        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumed = true }
        LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { resumed = false }
        LaunchedEffect(resumed, unread.map { it.messageId }) {
            if (resumed) unread.forEach { app.online.markRead(open, it.messageId) }
        }
        var draft by rememberSaveable(open) { mutableStateOf("") }

        Column(modifier.fillMaxSize().imePadding().padding(16.dp)) {
            TextButton(onClick = { openId = null }) { Text("Back") }
            Text(nameOf(open), style = MaterialTheme.typography.titleLarge)
            Text(if (link.peerId == open) "Connected directly" else internet)
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), reverseLayout = true) {
                items(chat.asReversed(), key = { it.messageId }) { message ->
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        horizontalAlignment = if (message.outgoing) Alignment.End else Alignment.Start
                    ) {
                        Card { Text(message.text, Modifier.padding(12.dp)) }
                        if (message.outgoing) MessageDeliveryStatus(MessageStatus.valueOf(message.status))
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it.take(2000) },
                    label = { Text("Message") },
                    modifier = Modifier.weight(1f),
                    maxLines = 4
                )
                TextButton(
                    onClick = {
                        app.online.send(open, draft.trim())
                        draft = ""
                    },
                    enabled = draft.isNotBlank()
                ) { Text("Send") }
            }
        }
    }
}
