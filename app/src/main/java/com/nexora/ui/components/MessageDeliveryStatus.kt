package com.nexora.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.nexora.messaging.MessageStatus

@Composable
fun MessageDeliveryStatus(
    status: MessageStatus,
    modifier: Modifier = Modifier
) {
    val label = when (status) {
        MessageStatus.QUEUED -> "Queued · sends automatically when online"
        MessageStatus.SENDING -> "Sent, waiting for delivery"
        MessageStatus.HOP_ACCEPTED -> "Relayed"
        MessageStatus.DELIVERED -> "Delivered"
        MessageStatus.READ -> "Read"
        MessageStatus.EXPIRED -> "Expired"
        MessageStatus.FAILED -> "Failed"
    }

    Text(
        text = label,
        modifier = modifier,
        style = MaterialTheme.typography.labelSmall,
        color = when (status) {
            MessageStatus.DELIVERED, MessageStatus.READ -> MaterialTheme.colorScheme.primary
            MessageStatus.FAILED, MessageStatus.EXPIRED -> MaterialTheme.colorScheme.error
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        }
    )
}
