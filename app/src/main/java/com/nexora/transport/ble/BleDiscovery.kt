package com.nexora.transport.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.location.LocationManager
import android.os.Build
import android.os.ParcelUuid
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.nexora.identity.SettingsRepository
import com.nexora.storage.PeerDao
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class LivePeer(val peerId: String, val name: String, val rssi: Int, val seenAt: Long)

data class DiscoveryState(
    val scanning: Boolean = false,
    val advertising: Boolean = false,
    val peers: List<LivePeer> = emptyList(),
    val scanError: String? = null,
    val advertiseError: String? = null
)

/**
 * Foreground-only BLE discovery: advertises this phone and scans for other
 * NEXORA phones. It does not connect or transfer messages.
 * All methods must be called on the main thread.
 */
@SuppressLint("MissingPermission") // Checked in start(); SecurityException is also caught.
class BleDiscovery(
    private val context: Context,
    private val scope: CoroutineScope,
    private val settings: SettingsRepository,
    private val peerDao: PeerDao
) {
    private val serviceUuid = ParcelUuid(UUID.fromString("7b1e4c2a-9d3f-4f6b-a1c8-5e2d0b9f3a71"))
    private val manufacturerId = 0xFFFF // Reserved for testing; replace before release.

    private val _state = MutableStateFlow(DiscoveryState())
    val state = _state.asStateFlow()

    private val adapter: BluetoothAdapter?
        get() = context.getSystemService(BluetoothManager::class.java)?.adapter

    private var wanted = false
    private var advertiseCallback: AdvertiseCallback? = null
    private var advertiseJob: Job? = null
    private var expiryJob: Job? = null
    private val lastSaved = mutableMapOf<String, Long>()

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val bytes = result.scanRecord?.getManufacturerSpecificData(manufacturerId) ?: return
            val payload = PeerPayload.decode(bytes) ?: return
            onPeer(payload, result.rssi)
        }

        override fun onScanFailed(errorCode: Int) {
            stop()
            _state.update { it.copy(scanError = "Scan failed (code $errorCode). Wait 30 seconds and retry.") }
        }
    }

    init {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                val newState = intent?.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1)
                if (wanted && newState != BluetoothAdapter.STATE_ON) {
                    stop()
                    _state.update { it.copy(scanError = "Bluetooth was turned off.") }
                }
            }
        }
        ContextCompat.registerReceiver(
            context, receiver,
            IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    fun start() {
        wanted = true
        resume()
    }

    fun stop() {
        wanted = false
        pause()
    }

    /** Called when the app returns to the screen. */
    fun resume() {
        if (!wanted || _state.value.scanning) return
        val problem = problem()
        if (problem != null) {
            fail(problem)
            return
        }
        try {
            val scanner = adapter?.bluetoothLeScanner ?: return fail("BLE scanning is unavailable.")
            scanner.startScan(
                listOf(ScanFilter.Builder().setServiceUuid(serviceUuid).build()),
                ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),
                scanCallback
            )
        } catch (e: SecurityException) {
            return fail("Nearby permission was denied.")
        }
        _state.value = DiscoveryState(scanning = true)

        // Re-advertise whenever the name or privacy settings change.
        advertiseJob = scope.launch {
            settings.settings
                .filter { it.deviceId.isNotEmpty() }
                .map { Triple(it.discoverable, it.deviceId, if (it.shareUsername) it.username else "") }
                .distinctUntilChanged()
                .collectLatest { (discoverable, id, name) ->
                    stopAdvertising()
                    if (discoverable) startAdvertising(PeerPayload(id, name))
                }
        }
        expiryJob = scope.launch {
            while (isActive) {
                delay(2_000)
                val cutoff = SystemClock.elapsedRealtime() - PEER_TIMEOUT_MS
                _state.update { s -> s.copy(peers = s.peers.filter { it.seenAt >= cutoff }) }
            }
        }
    }

    /** Called when the app leaves the screen. Nothing runs in the background. */
    fun pause() {
        advertiseJob?.cancel()
        expiryJob?.cancel()
        stopAdvertising()
        if (_state.value.scanning) {
            try {
                adapter?.bluetoothLeScanner?.stopScan(scanCallback)
            } catch (_: SecurityException) {
            } catch (_: IllegalStateException) { // Bluetooth already off.
            }
        }
        lastSaved.clear()
        _state.value = DiscoveryState()
    }

    private fun fail(message: String) {
        wanted = false
        _state.value = DiscoveryState(scanError = message)
    }

    private fun problem(): String? {
        val bluetooth = adapter ?: return "This phone has no Bluetooth."
        if (!BlePermissions.granted(context)) return "Nearby permission is needed."
        if (!bluetooth.isEnabled) return "Turn Bluetooth on, then start again."
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && !locationOn()) {
            return "Turn Location on. Android 11 and older require it for BLE scanning."
        }
        return null
    }

    private fun locationOn(): Boolean {
        val lm = context.getSystemService(LocationManager::class.java) ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            lm.isLocationEnabled
        } else {
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        }
    }

    private fun startAdvertising(payload: PeerPayload) {
        val advertiser = adapter?.bluetoothLeAdvertiser
        if (advertiser == null) {
            _state.update { it.copy(advertiseError = "This phone can scan but cannot be discovered.") }
            return
        }
        val callback = object : AdvertiseCallback() {
            override fun onStartSuccess(settingsInEffect: AdvertiseSettings) {
                _state.update { it.copy(advertising = true, advertiseError = null) }
            }

            override fun onStartFailure(errorCode: Int) {
                _state.update {
                    it.copy(advertising = false, advertiseError = "Advertising failed (code $errorCode).")
                }
            }
        }
        try {
            advertiser.startAdvertising(
                AdvertiseSettings.Builder()
                    .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
                    .setConnectable(false)
                    .setTimeout(0)
                    .build(),
                AdvertiseData.Builder().addServiceUuid(serviceUuid).build(),
                AdvertiseData.Builder().addManufacturerData(manufacturerId, payload.encode()).build(),
                callback
            )
            advertiseCallback = callback
        } catch (e: SecurityException) {
            _state.update { it.copy(advertiseError = "Advertise permission was denied.") }
        }
    }

    private fun stopAdvertising() {
        val callback = advertiseCallback ?: return
        advertiseCallback = null
        try {
            adapter?.bluetoothLeAdvertiser?.stopAdvertising(callback)
        } catch (_: SecurityException) {
        } catch (_: IllegalStateException) {
        }
        _state.update { it.copy(advertising = false) }
    }

    private fun onPeer(payload: PeerPayload, rssi: Int) {
        if (!_state.value.scanning) return
        val now = SystemClock.elapsedRealtime()
        val peer = LivePeer(payload.deviceId, payload.name.ifBlank { "Unnamed device" }, rssi, now)
        _state.update { s ->
            s.copy(peers = (s.peers.filterNot { it.peerId == peer.peerId } + peer).sortedBy { it.peerId })
        }
        // Scan results arrive many times a second, so limit database writes.
        if (now - (lastSaved[peer.peerId] ?: -SAVE_EVERY_MS) >= SAVE_EVERY_MS) {
            lastSaved[peer.peerId] = now
            scope.launch { peerDao.recordSighting(peer.peerId, peer.name, System.currentTimeMillis()) }
        }
    }

    private companion object {
        const val PEER_TIMEOUT_MS = 15_000L
        const val SAVE_EVERY_MS = 10_000L
    }
}
