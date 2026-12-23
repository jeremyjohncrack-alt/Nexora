package com.nexora.transport.wifi

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.nexora.NexoraApplication
import com.nexora.messaging.MessageStatus
import com.nexora.security.SecureChannel
import com.nexora.storage.MessageEntity
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.GeneralSecurityException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class LinkState(
    val phones: List<WifiP2pDevice> = emptyList(),
    val peerId: String? = null,
    val peerName: String = "",
    val status: String = "Not connected"
)

/**
 * One Wi-Fi Direct connection to one phone, protected by TLS (see SecureChannel).
 * Public methods must be called on the main thread.
 */
@SuppressLint("MissingPermission")
class WifiDirectLink(private val app: NexoraApplication) {
    private val manager = app.getSystemService(WifiP2pManager::class.java)
    private val channel = manager?.initialize(app, app.mainLooper, null)
    private val messages get() = app.database.messageDao()

    private val _state = MutableStateFlow(LinkState())
    val state = _state.asStateFlow()

    private var session: Job? = null
    private var server: ServerSocket? = null
    /** The raw TCP socket. Closing it is safe on the main thread and ends TLS too. */
    private var socket: Socket? = null
    private var output: DataOutputStream? = null
    private val writeLock = Mutex()
    private var visible = false
    private var openPeerId: String? = null

    init {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                val m = manager ?: return
                val c = channel ?: return
                try {
                    when (intent?.action) {
                        WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION ->
                            m.requestPeers(c) { list ->
                                _state.update { it.copy(phones = list.deviceList.toList()) }
                            }
                        WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION ->
                            m.requestConnectionInfo(c) { info ->
                                if (info.groupFormed) open(info) else if (session != null) close("Not connected")
                            }
                    }
                } catch (_: SecurityException) {
                    status("Nearby permission is needed.")
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
        }
        ContextCompat.registerReceiver(app, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
    }

    fun requiredPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= 33) {
            arrayOf(Manifest.permission.NEARBY_WIFI_DEVICES)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        }

    fun hasPermission() = requiredPermissions().all {
        ContextCompat.checkSelfPermission(app, it) == PackageManager.PERMISSION_GRANTED
    }

    fun findPhones() {
        val m = manager ?: return status("Wi-Fi Direct is not supported.")
        val c = channel ?: return status("Wi-Fi Direct is not available.")
        if (!hasPermission()) return status("Nearby permission is needed.")
        m.discoverPeers(c, result("Searching. Keep Chats open on both phones.", "Search failed"))
    }

    fun connect(device: WifiP2pDevice) {
        val m = manager ?: return
        val c = channel ?: return
        if (!hasPermission()) return status("Nearby permission is needed.")
        val config = WifiP2pConfig().apply { deviceAddress = device.deviceAddress }
        m.connect(c, config, result("Invitation sent. Accept it on the other phone.", "Connect failed"))
    }

    fun disconnect() {
        val m = manager
        val c = channel
        if (m != null && c != null) m.removeGroup(c, null)
        close("Not connected")
    }

    private fun result(ok: String, failed: String) = object : WifiP2pManager.ActionListener {
        override fun onSuccess() = status(ok)
        override fun onFailure(reason: Int) =
            status("$failed (code $reason). Check Wi-Fi (and Location on Android 12 or older).")
    }

    private fun status(text: String) = _state.update { it.copy(status = text) }

    private fun open(info: WifiP2pInfo) {
        if (session?.isActive == true) return
        status("Securing connection")
        session = app.scope.launch {
            try {
                val (tls, remoteId) = withContext(Dispatchers.IO) {
                    val plain = if (info.isGroupOwner) {
                        ServerSocket(PORT).also { server = it }.use {
                            it.soTimeout = 30_000
                            it.accept()
                        }
                    } else {
                        dial(info)
                    }
                    socket = plain
                    plain.soTimeout = 10_000 // Handshake and greeting must be prompt.
                    SecureChannel.wrap(plain, info.isGroupOwner)
                }
                output = DataOutputStream(tls.outputStream)
                val me = app.settings.settings.first { it.deviceId.isNotEmpty() }
                write(HELLO, "", if (me.shareUsername) me.username else "")
                read(tls, remoteId)
            } catch (_: IOException) {
                // Handled below. The user can reconnect.
            } catch (_: GeneralSecurityException) {
                // Key or certificate problem. Never fall back to plain text.
            } finally {
                if (session === coroutineContext[Job]) close("Connection closed. Tap Disconnect, then retry.")
            }
        }
    }

    private suspend fun dial(info: WifiP2pInfo): Socket {
        repeat(10) {
            val s = Socket()
            try {
                s.connect(InetSocketAddress(info.groupOwnerAddress, PORT), 3_000)
                return s
            } catch (_: IOException) {
                s.close()
                delay(1_000)
            }
        }
        throw IOException("Could not reach the other phone")
    }

    /** Frames are three strings: type, ID, body. remoteId comes from the TLS certificate. */
    private suspend fun read(s: Socket, remoteId: String) {
        val input = DataInputStream(s.getInputStream())
        var greeted = false
        while (true) {
            val (type, id, body) = withContext(Dispatchers.IO) {
                Triple(input.readUTF(), input.readUTF(), input.readUTF())
            }
            val blocked = app.database.peerDao().observeAll().first()
                .any { it.peerId == remoteId && it.blocked }
            if (blocked) return
            if (!greeted) {
                if (type != HELLO) return
                greeted = true
                s.soTimeout = 0
                val name = body.ifBlank { "Unnamed device" }
                app.database.peerDao().recordSighting(remoteId, name, System.currentTimeMillis())
                _state.update {
                    it.copy(
                        peerId = remoteId, peerName = name,
                        status = "Connected to $name (encrypted). Their ID: $remoteId"
                    )
                }
                startService()
                messages.pending(remoteId).forEach { transmit(it) }
                messages.readIncoming(remoteId).forEach { write(READ, it, "") }
                continue
            }
            when (type) {
                MSG -> {
                    val added = messages.insert(
                        MessageEntity(
                            id, remoteId, false, body.take(MAX_TEXT),
                            System.currentTimeMillis(), MessageStatus.DELIVERED.name
                        )
                    ) != -1L
                    write(ACK, id, "") // Sent only after the message is stored.
                    if (visible && openPeerId == remoteId) {
                        markRead(id)
                    } else if (added) {
                        Notifications.message(app, remoteId, _state.value.peerName)
                    }
                }
                ACK -> messages.markDelivered(id, remoteId)
                READ -> messages.markReadByPeer(id, remoteId)
            }
        }
    }

    private suspend fun write(type: String, id: String, body: String) {
        val out = output ?: return
        try {
            writeLock.withLock {
                withContext(Dispatchers.IO) {
                    out.writeUTF(type)
                    out.writeUTF(id)
                    out.writeUTF(body)
                    out.flush()
                }
            }
        } catch (_: IOException) {
            socket?.close() // Ends the read loop, which cleans up.
        }
    }

    private suspend fun transmit(message: MessageEntity) {
        messages.markSending(message.messageId)
        write(MSG, message.messageId, message.text)
    }

    fun send(peerId: String, text: String) {
        app.scope.launch {
            val message = MessageEntity(
                UUID.randomUUID().toString(), peerId, true, text.take(MAX_TEXT),
                System.currentTimeMillis(), MessageStatus.QUEUED.name
            )
            messages.insert(message)
            if (_state.value.peerId == peerId) transmit(message)
        }
    }

    fun setVisible(value: Boolean) {
        visible = value
    }

    fun setOpenChat(peerId: String?) {
        openPeerId = peerId
    }

    fun markRead(messageId: String) {
        app.scope.launch {
            messages.markReadHere(messageId)
            write(READ, messageId, "")
        }
    }

    private fun startService() {
        try {
            ContextCompat.startForegroundService(app, Intent(app, ConnectionService::class.java))
        } catch (_: IllegalStateException) {
            // Android 12+ may refuse if the app is already in the background.
        }
    }

    private fun close(text: String) {
        val old = session
        session = null
        old?.cancel()
        try {
            server?.close()
            socket?.close()
        } catch (_: IOException) {
        }
        server = null
        socket = null
        output = null
        app.stopService(Intent(app, ConnectionService::class.java))
        _state.update { it.copy(peerId = null, peerName = "", status = text) }
        app.scope.launch { messages.requeueUnacknowledged() }
    }

    private companion object {
        const val PORT = 8988
        const val MAX_TEXT = 2000
        const val HELLO = "HELLO"
        const val MSG = "MSG"
        const val ACK = "ACK"
        const val READ = "READ"
    }
}
