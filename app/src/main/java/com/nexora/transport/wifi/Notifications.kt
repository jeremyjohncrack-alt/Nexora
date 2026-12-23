package com.nexora.transport.wifi

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.nexora.MainActivity

object Notifications {
    private const val MESSAGES = "messages"
    private const val CONNECTION = "connection"

    fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(MESSAGES, "Messages", NotificationManager.IMPORTANCE_HIGH)
        )
        manager.createNotificationChannel(
            NotificationChannel(CONNECTION, "Nearby connection", NotificationManager.IMPORTANCE_LOW)
        )
    }

    private fun builder(context: Context, channel: String) =
        NotificationCompat.Builder(context, channel)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentIntent(
                PendingIntent.getActivity(
                    context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
                )
            )

    fun connection(context: Context): Notification =
        builder(context, CONNECTION)
            .setContentTitle("NEXSOREX is connected")
            .setContentText("Listening for messages from the connected phone")
            .setOngoing(true)
            .build()

    /** The message text is left out so it does not show on the lock screen. */
    @SuppressLint("MissingPermission")
    fun message(context: Context, peerId: String, name: String) {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return
        manager.notify(
            peerId.hashCode(),
            builder(context, MESSAGES).setContentTitle(name).setContentText("New message")
                .setAutoCancel(true).build()
        )
    }
}
