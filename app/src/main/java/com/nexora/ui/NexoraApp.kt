package com.nexora.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PersonOutline
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexora.NexoraApplication
import com.nexora.identity.UserSettings
import com.nexora.messaging.MessageStatus
import com.nexora.ui.components.BrandHeader
import com.nexora.ui.components.WaveBackground
import com.nexora.ui.screens.ChatsScreen
import com.nexora.ui.screens.HomeScreen
import com.nexora.ui.screens.NearbyScreen
import com.nexora.ui.screens.ProfileScreen
import com.nexora.ui.screens.SettingsScreen

@Composable
fun NexoraApp(app: NexoraApplication, settings: UserSettings) {
    val items = listOf(
        "Home" to Icons.Default.Home,
        "Nearby" to Icons.Default.Radar,
        "Profile" to Icons.Default.PersonOutline,
        "Settings" to Icons.Default.Settings
    )
    var selected by rememberSaveable { mutableIntStateOf(0) }
    var showChats by rememberSaveable { mutableStateOf(false) }
    val messages by remember { app.database.messageDao().observeAll() }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val unread = messages.count { !it.outgoing && it.status != MessageStatus.READ.name }
    val inChats = selected == 0 && showChats

    Box(Modifier.background(MaterialTheme.colorScheme.background)) {
        WaveBackground()
        Scaffold(
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onBackground,
            bottomBar = {
                NavigationBar {
                    items.forEachIndexed { index, (label, icon) ->
                        NavigationBarItem(
                            selected = selected == index,
                            onClick = {
                                selected = index
                                showChats = false
                            },
                            icon = { Icon(icon, contentDescription = label) },
                            label = { Text(label) }
                        )
                    }
                }
            }
        ) { innerPadding ->
            Column(Modifier.padding(innerPadding).consumeWindowInsets(innerPadding)) {
                if (inChats) BackHandler { showChats = false }
                if (selected != 3) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        if (inChats) {
                            IconButton(onClick = { showChats = false }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to Home")
                            }
                        }
                        BrandHeader()
                        Spacer(Modifier.weight(1f))
                        if (selected == 0 && !showChats) {
                            IconButton(onClick = { showChats = true }, modifier = Modifier.padding(end = 16.dp, top = 16.dp)) {
                                BadgedBox(badge = { if (unread > 0) Badge { Text("$unread") } }) {
                                    Icon(Icons.Default.ChatBubbleOutline, contentDescription = "Chats")
                                }
                            }
                        }
                    }
                }
                val rest = Modifier.weight(1f)
                when (selected) {
                    0 -> if (showChats) ChatsScreen(app, rest) else HomeScreen(app, settings.username, rest)
                    1 -> NearbyScreen(app, rest)
                    2 -> ProfileScreen(app, settings, rest)
                    else -> SettingsScreen(app, settings, rest)
                }
            }
        }
    }
}
