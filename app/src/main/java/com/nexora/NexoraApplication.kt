package com.nexora

import android.app.Application
import com.nexora.identity.SettingsRepository
import com.nexora.storage.NexoraDatabase
import com.nexora.transport.ble.BleDiscovery
import com.nexora.transport.wifi.Notifications
import com.nexora.transport.wifi.WifiDirectLink
import com.nexora.ui.screens.PostStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Holds the objects that must outlive individual screens. */
class NexoraApplication : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val settings by lazy { SettingsRepository(this) }
    val database by lazy { NexoraDatabase.create(this) }
    val discovery by lazy { BleDiscovery(this, scope, settings, database.peerDao()) }
    val link by lazy { WifiDirectLink(this) }

    override fun onCreate() {
        super.onCreate()
        Notifications.createChannels(this)
        scope.launch {
            database.messageDao().requeueUnacknowledged()
            settings.ensureDeviceId()
        }
    }

    suspend fun clearLocalData() {
        discovery.stop()
        link.disconnect()
        database.messageDao().deleteAll()
        database.peerDao().deleteAll()
        PostStore.clear(this)
        settings.reset()
    }
}
