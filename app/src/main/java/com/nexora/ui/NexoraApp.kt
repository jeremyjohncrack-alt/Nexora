package com.nexora.ui

import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.PersonOutline
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.nexora.NexoraApplication
import com.nexora.identity.UserSettings
import com.nexora.ui.screens.ChatsScreen
import com.nexora.ui.screens.NearbyScreen
import com.nexora.ui.screens.ProfileScreen
import com.nexora.ui.screens.SettingsScreen

private data class NavItem(val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector)

@Composable
fun NexoraApp(app: NexoraApplication, settings: UserSettings) {
    val items = listOf(
        NavItem("Chats", Icons.Default.ChatBubbleOutline),
        NavItem("Nearby", Icons.Default.Radar),
        NavItem("Profile", Icons.Default.PersonOutline),
        NavItem("Settings", Icons.Default.Settings)
    )
    var selected by rememberSaveable { mutableIntStateOf(0) }

    Scaffold(
        bottomBar = {
            NavigationBar {
                items.forEachIndexed { index, item ->
                    NavigationBarItem(
                        selected = selected == index,
                        onClick = { selected = index },
                        icon = { Icon(item.icon, contentDescription = item.label) },
                        label = { androidx.compose.material3.Text(item.label) }
                    )
                }
            }
        }
    ) { innerPadding ->
        when (selected) {
            0 -> ChatsScreen(app, Modifier.padding(innerPadding).consumeWindowInsets(innerPadding))
            1 -> NearbyScreen(app, Modifier.padding(innerPadding))
            2 -> ProfileScreen(app, settings, Modifier.padding(innerPadding))
            else -> SettingsScreen(app, settings, Modifier.padding(innerPadding))
        }
    }
}
