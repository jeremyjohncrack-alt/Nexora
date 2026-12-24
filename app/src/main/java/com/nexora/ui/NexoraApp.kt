package com.nexora.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.PersonOutline
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.nexora.NexoraApplication
import com.nexora.identity.UserSettings
import com.nexora.relay.RelaySwitch
import com.nexora.ui.components.BrandHeader
import com.nexora.ui.components.WaveBackground
import com.nexora.ui.screens.ChatsScreen
import com.nexora.ui.screens.DiscoverScreen
import com.nexora.ui.screens.ProfileScreen
import com.nexora.ui.screens.PublishProfile
import com.nexora.ui.screens.SettingsScreen

@Composable
fun NexoraApp(app: NexoraApplication, settings: UserSettings) {
    val items = listOf(
        "Chats" to Icons.Default.ChatBubbleOutline,
        "Discover" to Icons.Default.Radar,
        "Profile" to Icons.Default.PersonOutline,
        "Settings" to Icons.Default.Settings
    )
    var selected by rememberSaveable { mutableIntStateOf(0) }
    var chatWith by rememberSaveable { mutableStateOf<String?>(null) }
    PublishProfile(app, settings)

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
                            onClick = { selected = index },
                            icon = { Icon(icon, contentDescription = label) },
                            label = { Text(label) }
                        )
                    }
                }
            }
        ) { innerPadding ->
            Column(Modifier.padding(innerPadding).consumeWindowInsets(innerPadding)) {
                if (selected != 3) BrandHeader()
                if (selected == 1) RelaySwitch(app)
                val rest = Modifier.weight(1f)
                when (selected) {
                    0 -> ChatsScreen(app, rest, chatWith) { chatWith = null }
                    1 -> DiscoverScreen(app, settings.deviceId, { chatWith = it; selected = 0 }, rest)
                    2 -> ProfileScreen(app, settings, rest)
                    else -> SettingsScreen(app, settings, rest)
                }
            }
        }
    }
}
