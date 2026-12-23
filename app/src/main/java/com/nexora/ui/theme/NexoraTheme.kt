package com.nexora.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Dark = darkColorScheme(
    primary = Color(0xFF2EF2A6),
    onPrimary = Color(0xFF00281A),
    secondaryContainer = Color(0xFF0F4A35),
    onSecondaryContainer = Color(0xFF7CFFCB),
    background = Color(0xFF02080A),
    onBackground = Color(0xFFF0F7F5),
    surface = Color(0xFF07130F),
    onSurface = Color(0xFFF0F7F5),
    surfaceContainer = Color(0xE60A1816),
    surfaceContainerHighest = Color(0xCC12262A)
)

private val Light = lightColorScheme(
    primary = Color(0xFF087A53),
    secondaryContainer = Color(0xFFCDEFE0),
    background = Color(0xFFF5FAF7),
    onBackground = Color(0xFF10231B)
)

@Composable
fun NexoraTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (darkTheme) Dark else Light, content = content)
}
