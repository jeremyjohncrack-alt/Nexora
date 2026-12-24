package com.nexora.relay

import android.Manifest
import android.annotation.SuppressLint
import android.app.Service
import android.bluetooth.*
import android.bluetooth.le.*
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.*
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.google.crypto.tink.HybridDecrypt
import com.google.crypto.tink.HybridEncrypt
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.TinkProtoKeysetFormat
import com.google.crypto.tink.hybrid.HybridConfig
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import com.nexora.NexoraApplication
import com.nexora.messaging.MessageStatus
import com.nexora.security.SecureChannel
import com.nexora.storage.MessageEntity
import com.nexora.transport.wifi.Notifications
import java.io.ByteArrayOutputStream
import java.security.*
import java.security.spec.X509EncodedKeySpec
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

private val SERVICE = UUID.fromString("7b1e4c2a-9d3f-4f6b-a1c8-5e2d0b9f3a80")
private val INBOX = UUID.fromString("7b1e4c2a-9d3f-4f6b-a1c8-5e2d0b9f3a81")
private const val MAX_HOPS = 5
private const val LIFETIME_MS = 24 * 60 * 60 * 1000L

/**
 * Store-and-forward over Bluetooth LE. Phones pass each other public key cards and
 * sealed envelopes. A relaying phone sees only the destination ID, never the text.
 * Experimental and not audited.
 */
@SuppressLint("MissingPermission")
class BleRelay private constructor(private val app: NexoraApplication) {
    val running = MutableStateFlow(false)
    val status = MutableStateFlow("Relay is off")

    private val main = Handler(Looper.getMainLooper())
    private val lock = Mutex()
    private val prefs = app.getSharedPreferences("relay", Context.MODE_PRIVATE)
    private val cards = JSONObject(prefs.getString("cards", "{}")!!)
    private val envelopes = JSONObject(prefs.getString("env", "{}")!!)
    private val manager get() = app.getSystemService(BluetoothManager::class.java)
    private var server: BluetoothGattServer? = null
    private var loop: Job? = null
    private var busy: BluetoothGatt? = null
    private var busySince = 0L
    private val visited = mutableMapOf<String, Long>()
    private val incoming = mutableMapOf<String, ByteArrayOutputStream>()

    fun permissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= 31) arrayOf(
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_ADVERTISE,
            Manifest.permission.BLUETOOTH_CONNECT
        ) else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

    fun allowed() = permissions().all {
        ContextCompat.checkSelfPermission(app, it) == PackageManager.PERMISSION_GRANTED
    }

    private val advertising = object : AdvertiseCallback() {
        override fun onStartFailure(errorCode: Int) {
            status.value = "This phone can send but not receive relays (code $errorCode)"
        }
    }

    private val scanning = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) = visit(result.device)
    }

    private val serving = object : BluetoothGattServerCallback() {
        override fun onCharacteristicWriteRequest(
            device: BluetoothDevice, requestId: Int, characteristic: BluetoothGattCharacteristic,
            preparedWrite: Boolean, responseNeeded: Boolean, offset: Int, value: ByteArray
        ) {
            val chunk = value.copyOf()
            if (responseNeeded) server?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, 0, null)
            main.post {
                if (chunk.isEmpty()) return@post
                val buffer = incoming.getOrPut(device.address) { ByteArrayOutputStream() }
                buffer.write(chunk, 1, chunk.size - 1)
                if (buffer.size() > 400_000) incoming.remove(device.address)
                else if (chunk[0] == 1.toByte()) {
                    incoming.remove(device.address)
                    receive(buffer.toString("UTF-8"))
                }
            }
        }
    }

    fun start() {
        if (running.value) return
        val adapter = manager.adapter
        if (!allowed() || adapter == null || !adapter.isEnabled) {
            status.value = "Turn Bluetooth on and allow the permission"
            return
        }
        server = manager.openGattServer(app, serving)?.apply {
            val service = BluetoothGattService(SERVICE, BluetoothGattService.SERVICE_TYPE_PRIMARY)
            service.addCharacteristic(
                BluetoothGattCharacteristic(
                    INBOX, BluetoothGattCharacteristic.PROPERTY_WRITE,
                    BluetoothGattCharacteristic.PERMISSION_WRITE
                )
            )
            addService(service)
        }
        adapter.bluetoothLeAdvertiser?.startAdvertising(
            AdvertiseSettings.Builder().setConnectable(true).setTimeout(0)
                .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_BALANCED).build(),
            AdvertiseData.Builder().addServiceUuid(ParcelUuid(SERVICE)).build(),
            advertising
        )
        adapter.bluetoothLeScanner?.startScan(
            listOf(ScanFilter.Builder().setServiceUuid(ParcelUuid(SERVICE)).build()),
            ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_BALANCED).build(),
            scanning
        )
        running.value = true
        status.value = "Relay is on"
        ContextCompat.startForegroundService(app, Intent(app, RelayService::class.java))
        loop = app.scope.launch {
            while (isActive) {
                lock.withLock { sealQueued() }
                delay(10_000)
            }
        }
    }

    fun stop() {
        loop?.cancel()
        try {
            manager.adapter?.bluetoothLeScanner?.stopScan(scanning)
            manager.adapter?.bluetoothLeAdvertiser?.stopAdvertising(advertising)
            busy?.close()
            server?.close()
        } catch (_: Exception) {
        }
        busy = null
        server = null
        running.value = false
        status.value = "Relay is off"
        app.stopService(Intent(app, RelayService::class.java))
    }

    private fun encode(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)
    private fun decode(text: String) = Base64.decode(text, Base64.NO_WRAP)
    private fun idOf(cert: ByteArray) = MessageDigest.getInstance("SHA-256").digest(cert)
        .take(8).joinToString("") { "%02x".format(it) }

    private fun keyStore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private fun myCert() = keyStore().getCertificate("nexsorex_identity").publicKey.encoded

    private fun sign(data: ByteArray) = Signature.getInstance("SHA256withECDSA").run {
        initSign(keyStore().getKey("nexsorex_identity", null) as PrivateKey)
        update(data)
        sign()
    }

    private fun verified(cert: ByteArray, data: ByteArray, signature: ByteArray) =
        Signature.getInstance("SHA256withECDSA").run {
            initVerify(KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(cert)))
            update(data)
            verify(signature)
        }

    private fun boxKeys() = run {
        HybridConfig.register()
        AndroidKeysetManager.Builder()
            .withSharedPref(app, "keyset", "nexsorex_box")
            .withKeyTemplate(KeyTemplates.get("ECIES_P256_HKDF_HMAC_SHA256_AES128_GCM"))
            .withMasterKeyUri("android-keystore://nexsorex_master")
            .build().keysetHandle
    }

    private suspend fun myCard(): JSONObject {
        val box = TinkProtoKeysetFormat.serializeKeysetWithoutSecret(boxKeys().publicKeysetHandle)
        val settings = app.settings.settings.first()
        return JSONObject().put("cert", encode(myCert())).put("box", encode(box))
            .put("sig", encode(sign(box)))
            .put("name", if (settings.shareUsername) settings.username else "")
    }

    private fun save() {
        val now = System.currentTimeMillis()
        envelopes.keys().asSequence().toList()
            .filter { envelopes.getJSONObject(it).getLong("e") < now }
            .forEach { envelopes.remove(it) }
        prefs.edit().putString("cards", cards.toString()).putString("env", envelopes.toString()).apply()
    }

    private fun seal(id: String, to: String, type: String, body: String, name: String) {
        val card = cards.optJSONObject(to) ?: return
        val inner = JSONObject().put("i", id).put("from", SecureChannel.myId()).put("to", to)
            .put("t", type).put("body", body).put("name", name).toString()
        val outer = JSONObject().put("p", inner).put("s", encode(sign(inner.toByteArray()))).toString()
        val sealed = TinkProtoKeysetFormat.parseKeysetWithoutSecret(decode(card.getString("box")))
            .getPrimitive(HybridEncrypt::class.java)
            .encrypt(outer.toByteArray(), "relay>$to".toByteArray())
        envelopes.put(
            id,
            JSONObject().put("i", id).put("to", to).put("h", 0).put("c", encode(myCert()))
                .put("d", encode(sealed)).put("e", System.currentTimeMillis() + LIFETIME_MS)
        )
    }

    private suspend fun sealQueued() {
        val settings = app.settings.settings.first()
        val name = if (settings.shareUsername) settings.username else ""
        app.database.messageDao().observeAll().first()
            .filter { it.outgoing && it.status == MessageStatus.QUEUED.name && !envelopes.has(it.messageId) }
            .forEach { seal(it.messageId, it.peerId, "MSG", it.text, name) }
        save()
    }

    private fun visit(device: BluetoothDevice) {
        val now = SystemClock.elapsedRealtime()
        if (busy != null && now - busySince > 30_000) {
            busy?.close()
            busy = null
        }
        if (!running.value || busy != null || now - (visited[device.address] ?: -30_000L) < 30_000) return
        visited[device.address] = now
        busySince = now
        app.scope.launch {
            val payload = lock.withLock {
                val allCards = JSONArray().put(myCard())
                cards.keys().forEach { allCards.put(cards.getJSONObject(it)) }
                val forward = JSONArray()
                envelopes.keys().asSequence().map { envelopes.getJSONObject(it) }
                    .filter { !it.optBoolean("x") && it.getInt("h") < MAX_HOPS }
                    .take(40)
                    .forEach { forward.put(JSONObject(it.toString()).put("h", it.getInt("h") + 1)) }
                JSONObject().put("cards", allCards).put("env", forward).toString().toByteArray()
            }
            if (busy == null && running.value) push(device, payload)
        }
    }

    private fun push(device: BluetoothDevice, data: ByteArray) {
        var size = 19
        var sent = 0
        val callback = object : BluetoothGattCallback() {
            private fun finish(gatt: BluetoothGatt) {
                gatt.close()
                if (busy == gatt) busy = null
            }

            @Suppress("DEPRECATION")
            private fun next(gatt: BluetoothGatt) {
                val target = gatt.getService(SERVICE)?.getCharacteristic(INBOX)
                if (target == null || sent >= data.size) return finish(gatt)
                val end = minOf(sent + size, data.size)
                target.value = byteArrayOf(if (end == data.size) 1 else 0) + data.copyOfRange(sent, end)
                sent = end
                if (!gatt.writeCharacteristic(target)) finish(gatt)
            }

            override fun onConnectionStateChange(gatt: BluetoothGatt, state: Int, newState: Int) {
                if (newState == BluetoothProfile.STATE_CONNECTED) gatt.requestMtu(517)
                else main.post { finish(gatt) }
            }

            override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, state: Int) {
                size = minOf(mtu - 4, 500)
                gatt.discoverServices()
            }

            override fun onServicesDiscovered(gatt: BluetoothGatt, state: Int) {
                main.post { next(gatt) }
            }

            override fun onCharacteristicWrite(
                gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, state: Int
            ) {
                main.post { if (state == BluetoothGatt.GATT_SUCCESS) next(gatt) else finish(gatt) }
            }
        }
        busy = device.connectGatt(app, false, callback, BluetoothDevice.TRANSPORT_LE)
    }

    private fun receive(text: String) {
        app.scope.launch {
            lock.withLock {
                try {
                    val json = JSONObject(text)
                    val me = SecureChannel.myId()
                    val newCards = json.getJSONArray("cards")
                    for (n in 0 until newCards.length()) learn(newCards.getJSONObject(n), me)
                    val list = json.getJSONArray("env")
                    for (n in 0 until list.length()) accept(list.getJSONObject(n), me)
                    save()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) { // Malformed data from another phone.
                }
            }
        }
    }

    private suspend fun learn(card: JSONObject, me: String) {
        val cert = decode(card.getString("cert"))
        val id = idOf(cert)
        if (id == me || (!cards.has(id) && cards.length() >= 100)) return
        if (!verified(cert, decode(card.getString("box")), decode(card.getString("sig")))) return
        val isNew = !cards.has(id)
        cards.put(id, card)
        if (isNew) {
            val name = card.optString("name").ifBlank { "Unnamed user" }
            app.database.peerDao().recordSighting(id, name, System.currentTimeMillis())
        }
    }

    private suspend fun accept(envelope: JSONObject, me: String) {
        val id = envelope.getString("i")
        val isAck = id.startsWith("ack-")
        if (envelopes.has(id) || envelopes.has("ack-$id")) return
        if (envelope.getInt("h") > MAX_HOPS || envelope.getString("d").length > 12_000) return
        envelope.put("e", minOf(envelope.getLong("e"), System.currentTimeMillis() + LIFETIME_MS))
        if (envelope.getString("to") != me) {
            if (envelopes.length() < 100) {
                envelopes.put(id, envelope)
                if (isAck) envelopes.remove(id.removePrefix("ack-"))
            }
            return
        }
        val outer = JSONObject(
            String(
                boxKeys().getPrimitive(HybridDecrypt::class.java)
                    .decrypt(decode(envelope.getString("d")), "relay>$me".toByteArray())
            )
        )
        val inner = outer.getString("p")
        val cert = decode(envelope.getString("c"))
        if (!verified(cert, inner.toByteArray(), decode(outer.getString("s")))) return
        val json = JSONObject(inner)
        val from = json.getString("from")
        if (from != idOf(cert) || json.getString("to") != me || json.getString("i") != id) return
        if (app.database.peerDao().observeAll().first().any { it.peerId == from && it.blocked }) return
        envelopes.put(id, envelope.put("x", true))
        val messages = app.database.messageDao()
        if (json.getString("t") == "ACK") {
            messages.markDelivered(json.getString("body"), from)
            envelopes.remove(json.getString("body"))
        } else {
            val name = json.optString("name").ifBlank { "Unnamed user" }
            app.database.peerDao().recordSighting(from, name, System.currentTimeMillis())
            val added = messages.insert(
                MessageEntity(
                    id, from, false, json.getString("body").take(2000),
                    System.currentTimeMillis(), MessageStatus.DELIVERED.name
                )
            ) != -1L
            seal("ack-$id", from, "ACK", id, "")
            if (added) Notifications.message(app, from, name)
        }
    }

    companion object {
        private var instance: BleRelay? = null
        fun get(app: NexoraApplication) = instance ?: BleRelay(app).also { instance = it }
    }
}

/** Visible notification while relaying, so Android lets it keep running. */
class RelayService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        // Android 11 and older need location access to keep scanning in the background.
        if (Build.VERSION.SDK_INT in 29..30) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        ServiceCompat.startForeground(this, 2, Notifications.connection(this), type)
        return START_NOT_STICKY
    }
}

@Composable
fun RelaySwitch(app: NexoraApplication) {
    val context = LocalContext.current
    val relay = remember(context) { BleRelay.get(app) }
    val running by relay.running.collectAsState()
    val status by relay.status.collectAsState()
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { relay.start() }
    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(status, Modifier.weight(1f))
        Switch(
            checked = running,
            onCheckedChange = { on ->
                if (!on) relay.stop()
                else if (relay.allowed()) relay.start()
                else launcher.launch(relay.permissions())
            }
        )
    }
}
