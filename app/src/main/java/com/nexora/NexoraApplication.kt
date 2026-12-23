package com.nexora

import android.app.Application
import com.nexora.cloud.OnlineMessenger
import com.nexora.identity.SettingsRepository
import com.nexora.storage.NexoraDatabase
import com.nexora.transport.ble.BleDiscovery
import com.nexora.transport.wifi.Notifications
import com.nexora.transport.wifi.WifiDirectLink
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
    val online by lazy { OnlineMessenger(this) }

    override fun onCreate() {
        super.onCreate()
        Notifications.createChannels(this)
        scope.launch {
            database.messageDao().requeueUnacknowledged()
            settings.ensureDeviceId()
            online.start()
        }
    }

    suspend fun clearLocalData() {
        discovery.stop()
        link.disconnect()
        online.reset()
        database.messageDao().deleteAll()
        database.peerDao().deleteAll()
        settings.reset()
        online.connect()
    }
}
