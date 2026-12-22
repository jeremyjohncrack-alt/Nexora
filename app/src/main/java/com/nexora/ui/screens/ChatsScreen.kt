package com.nexora.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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

@Composable
fun ChatsScreen(app: NexoraApplication, modifier: Modifier = Modifier) {
    val link by app.link.state.collectAsStateWithLifecycle()
    val messages by remember { app.database.messageDao().observeAll() }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val peers by remember { app.database.peerDao().observeAll() }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    fun nameOf(id: String) = peers.firstOrNull { it.peerId == id }?.displayName ?: "Unknown"

    val permissions = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { if (app.link.hasPermission()) app.link.findPhones() }

    val open = openId
    if (open == null) {
        LazyColumn(
            modifier = modifier.fillMaxSize(),
            contentPadding = PaddingValues(24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("NEXORA", style = MaterialTheme.typography.headlineLarge)
                    Text("Experimental: not encrypted. Use test messages only.", color = MaterialTheme.colorScheme.error)
                    NetworkIndicator(
                        state = if (link.peerId != null) NetworkState.CONNECTED else NetworkState.DISCONNECTED,
                        detail = link.status
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            val wanted = app.link.requiredPermissions().toMutableList()
                            if (Build.VERSION.SDK_INT >= 33) wanted += Manifest.permission.POST_NOTIFICATIONS
                            permissions.launch(wanted.toTypedArray())
                        }) { Text("Find phones") }
                        OutlinedButton(onClick = { app.link.disconnect() }) { Text("Disconnect") }
                    }
                }
            }
            if (link.peerId == null) {
                items(link.phones, key = { "phone-" + it.deviceAddress }) { phone ->
                    OutlinedButton(onClick = { app.link.connect(phone) }, modifier = Modifier.fillMaxWidth()) {
                        Text("Connect to ${phone.deviceName}")
                    }
                }
            }
            item { Text("Conversations", style = MaterialTheme.typography.titleMedium) }
            val ids = (listOfNotNull(link.peerId) + messages.asReversed().map { it.peerId }).distinct()
            if (ids.isEmpty()) item { Text("Connect to a phone to start a chat.") }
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
            onDispose { app.link.setOpenChat(null) }
        }
        val chat = messages.filter { it.peerId == open }
        val unread = chat.filter { !it.outgoing && it.status != MessageStatus.READ.name }
        // Only mark as read while the screen is actually showing.
        var resumed by remember { mutableStateOf(false) }
        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumed = true }
        LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { resumed = false }
        LaunchedEffect(resumed, unread.map { it.messageId }) {
            if (resumed) unread.forEach { app.link.markRead(it.messageId) }
        }
        var draft by rememberSaveable(open) { mutableStateOf("") }

        Column(modifier.fillMaxSize().imePadding().padding(16.dp)) {
            TextButton(onClick = { openId = null }) { Text("Back") }
            Text(nameOf(open), style = MaterialTheme.typography.titleLarge)
            Text(if (link.peerId == open) "Connected" else "Offline: messages will be queued")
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
                        app.link.send(open, draft.trim())
                        draft = ""
                    },
                    enabled = draft.isNotBlank()
                ) { Text("Send") }
            }
        }
    }
}
