package com.nexora.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

enum class NetworkState {
    CONNECTED,
    SEARCHING,
    DISCONNECTED
}

@Composable
fun NetworkIndicator(
    state: NetworkState,
    modifier: Modifier = Modifier,
    detail: String? = null
) {
    val (label, dotColor) = when (state) {
        NetworkState.CONNECTED -> "Connected to nearby devices" to Color(0xFF36C879)
        NetworkState.SEARCHING -> "Searching for relay devices" to Color(0xFFFFC247)
        NetworkState.DISCONNECTED -> "No nearby connection" to Color(0xFF9AA0A6)
    }

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        androidx.compose.foundation.layout.Box(
            Modifier.size(10.dp).background(dotColor, CircleShape)
        )
        Text(detail ?: label, style = MaterialTheme.typography.bodySmall)
    }
}
