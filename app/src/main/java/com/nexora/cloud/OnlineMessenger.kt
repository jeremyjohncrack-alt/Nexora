package com.nexora.cloud

import android.app.ActivityManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.util.Base64
import com.google.crypto.tink.HybridDecrypt
import com.google.crypto.tink.HybridEncrypt
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.TinkProtoKeysetFormat
import com.google.crypto.tink.hybrid.HybridConfig
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentChange
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Source
import com.nexora.NexoraApplication
import com.nexora.messaging.MessageStatus
import com.nexora.security.SecureChannel
import com.nexora.storage.MessageEntity
import com.nexora.transport.wifi.Notifications
import java.security.KeyFactory
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

/**
 * Internet delivery through Firestore. Each message is signed with this phone's
 * Keystore key and encrypted to the recipient with Tink, so Firebase cannot read it.
 * It can still see which IDs exchange messages and when. No forward secrecy; not audited.
 */
class OnlineMessenger(private val app: NexoraApplication) {
    private val auth get() = FirebaseAuth.getInstance()
    private val db get() = FirebaseFirestore.getInstance()
    private val messages get() = app.database.messageDao()

    private val _state = MutableStateFlow("Internet: offline")
    val state = _state.asStateFlow()

    /** The conversation on screen, so it does not raise notifications. */
    var openPeerId: String? = null

    private val connectLock = Mutex()
    private val receiveLock = Mutex()
    private var listener: ListenerRegistration? = null
    private var listeningAs = ""

    fun start() {
        app.getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) { connect() }
                override fun onLost(network: Network) { _state.value = "Internet: offline" }
            }
        )
    }

    private fun encode(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)
    private fun decode(text: String) = Base64.decode(text, Base64.NO_WRAP)

    private fun identity() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun sign(data: ByteArray): ByteArray = Signature.getInstance("SHA256withECDSA").run {
        initSign(identity().getKey("nexsorex_identity", null) as PrivateKey)
        update(data)
        sign()
    }

    private fun verified(key: PublicKey, data: ByteArray, signature: ByteArray) =
        Signature.getInstance("SHA256withECDSA").run {
            initVerify(key)
            update(data)
            verify(signature)
        }

    private fun boxKeys() = run {
        HybridConfig.register()
        AndroidKeysetManager.Builder()
            .withSharedPref(app, "keyset", "nexsorex_box")
            .withKeyTemplate(KeyTemplates.get("ECIES_P256_HKDF_HMAC_SHA256_AES128_GCM"))
            .withMasterKeyUri("android-keystore://nexsorex_master")
            .build()
            .keysetHandle
    }

    /** A peer's keys, accepted only if they match the ID. */
    private suspend fun peerKeys(id: String): Pair<PublicKey, ByteArray>? {
        val doc = db.collection("users").document(id).get(Source.SERVER).await()
        val cert = decode(doc.getString("cert") ?: return null)
        val fingerprint = MessageDigest.getInstance("SHA-256").digest(cert)
            .take(8).joinToString("") { "%02x".format(it) }
        if (fingerprint != id) return null
        val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(cert))
        val box = decode(doc.getString("box") ?: return null)
        if (!verified(key, box, decode(doc.getString("sig") ?: return null))) return null
        return key to box
    }

    fun connect() {
        app.scope.launch {
            connectLock.withLock {
                try {
                    withTimeout(30_000) {
                        val uid = (auth.currentUser ?: auth.signInAnonymously().await().user)!!.uid
                        val me = SecureChannel.myId()
                        val box = TinkProtoKeysetFormat
                            .serializeKeysetWithoutSecret(boxKeys().publicKeysetHandle)
                        db.collection("users").document(me).set(
                            mapOf(
                                "owner" to uid,
                                "cert" to encode(identity().getCertificate("nexsorex_identity").publicKey.encoded),
                                "box" to encode(box),
                                "sig" to encode(sign(box))
                            )
                        ).await()
                        if (listeningAs != me) listen(me)
                        _state.value = "Internet: ready"
                        flush()
                    }
                } catch (e: Exception) {
                    if (e is CancellationException && e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                    _state.value = "Internet: not available"
                }
            }
        }
    }

    private fun listen(me: String) {
        listener?.remove()
        listeningAs = me
        listener = db.collection("inbox").document(me).collection("items")
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    listeningAs = ""
                    _state.value = "Internet: check Firestore rules"
                    return@addSnapshotListener
                }
                snapshot?.documentChanges
                    ?.filter { it.type == DocumentChange.Type.ADDED }
                    ?.forEach { receive(me, it.document) }
            }
    }

    private fun receive(me: String, doc: DocumentSnapshot) {
        app.scope.launch {
            receiveLock.withLock {
                try {
                    handle(me, doc)
                    doc.reference.delete()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: java.security.GeneralSecurityException) {
                    doc.reference.delete() // Forged or unreadable.
                } catch (e: org.json.JSONException) {
                    doc.reference.delete()
                } catch (e: Exception) {
                    listeningAs = "" // Network problem: read it again on reconnect.
                }
            }
        }
    }

    private suspend fun handle(me: String, doc: DocumentSnapshot) {
        val from = doc.getString("from") ?: return
        if (app.database.peerDao().observeAll().first().any { it.peerId == from && it.blocked }) return
        val data = decode(doc.getString("data") ?: return)
        val outer = JSONObject(
            String(boxKeys().getPrimitive(HybridDecrypt::class.java).decrypt(data, "$from>$me".toByteArray()))
        )
        val inner = outer.getString("p")
        val senderKey = peerKeys(from)?.first ?: return
        if (!verified(senderKey, inner.toByteArray(), decode(outer.getString("s")))) return
        val json = JSONObject(inner)
        if (json.getString("from") != from || json.getString("to") != me) return
        val id = json.getString("id")
        when (json.getString("t")) {
            "MSG" -> {
                val name = json.optString("name").ifBlank { "Unnamed device" }
                app.database.peerDao().recordSighting(from, name, System.currentTimeMillis())
                val added = messages.insert(
                    MessageEntity(
                        id, from, false, json.getString("body").take(2000),
                        System.currentTimeMillis(), MessageStatus.DELIVERED.name
                    )
                ) != -1L
                post("ACK", from, id, "")
                val process = ActivityManager.RunningAppProcessInfo()
                ActivityManager.getMyMemoryState(process)
                val onScreen = openPeerId == from &&
                    process.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
                if (added && !onScreen) Notifications.message(app, from, name)
            }
            "ACK" -> messages.markDelivered(id, from)
            "READ" -> messages.markReadByPeer(id, from)
        }
    }

    private suspend fun post(type: String, to: String, id: String, body: String): Boolean {
        return try {
            withTimeout(15_000) {
                val box = peerKeys(to)?.second ?: return@withTimeout false
                val me = SecureChannel.myId()
                val settings = app.settings.settings.first()
                val inner = JSONObject()
                    .put("t", type).put("id", id).put("from", me).put("to", to).put("body", body)
                    .put("name", if (settings.shareUsername) settings.username else "")
                    .toString()
                val outer = JSONObject().put("p", inner).put("s", encode(sign(inner.toByteArray()))).toString()
                val sealed = TinkProtoKeysetFormat.parseKeysetWithoutSecret(box)
                    .getPrimitive(HybridEncrypt::class.java)
                    .encrypt(outer.toByteArray(), "$me>$to".toByteArray())
                db.collection("inbox").document(to).collection("items")
                    .add(mapOf("from" to me, "data" to encode(sealed))).await()
                true
            }
        } catch (e: Exception) {
            if (e is CancellationException && e !is kotlinx.coroutines.TimeoutCancellationException) throw e
            false
        }
    }

    private suspend fun deliver(message: MessageEntity) {
        if (post("MSG", message.peerId, message.messageId, message.text)) {
            messages.markSending(message.messageId)
        }
    }

    private suspend fun flush() {
        messages.observeAll().first()
            .filter { it.outgoing && it.status == MessageStatus.QUEUED.name }
            .forEach { deliver(it) }
    }

    /** Uses the direct Wi-Fi connection when there is one, otherwise the internet. */
    fun send(peerId: String, text: String) {
        if (app.link.state.value.peerId == peerId) {
            app.link.send(peerId, text)
            return
        }
        app.scope.launch {
            val message = MessageEntity(
                UUID.randomUUID().toString(), peerId, true, text.take(2000),
                System.currentTimeMillis(), MessageStatus.QUEUED.name
            )
            messages.insert(message)
            deliver(message)
        }
    }

    fun markRead(peerId: String, messageId: String) {
        if (app.link.state.value.peerId == peerId) {
            app.link.markRead(messageId)
            return
        }
        app.scope.launch {
            messages.markReadHere(messageId)
            post("READ", peerId, messageId, "")
        }
    }

    /** Used by Clear local data: the next connect publishes a new identity. */
    fun reset() {
        listener?.remove()
        listeningAs = ""
        app.getSharedPreferences("nexsorex_box", Context.MODE_PRIVATE).edit().clear().commit()
    }
}
