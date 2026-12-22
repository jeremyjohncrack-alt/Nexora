package com.nexora.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val NexoraDark = darkColorScheme(
    primary = Color(0xFF53D6A2),
    onPrimary = Color(0xFF06251A),
    secondary = Color(0xFF8BDCC0),
    background = Color(0xFF07110F),
    surface = Color(0xFF101D19),
    surfaceVariant = Color(0xFF1A2B25),
    onBackground = Color(0xFFEAF5EF),
    onSurface = Color(0xFFEAF5EF)
)

private val NexoraLight = lightColorScheme(
    primary = Color(0xFF087A53),
    onPrimary = Color.White,
    secondary = Color(0xFF286D55),
    background = Color(0xFFF5FAF7),
    surface = Color.White,
    surfaceVariant = Color(0xFFE6F1EB),
    onBackground = Color(0xFF10231B),
    onSurface = Color(0xFF10231B)
)

@Composable
fun NexoraTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) NexoraDark else NexoraLight,
        content = content
    )
}
