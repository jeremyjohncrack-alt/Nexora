package com.nexora.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.net.Socket
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PublicKey
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager

/**
 * TLS between two phones, each proving it holds a private key kept in Android Keystore.
 * A phone's ID is a fingerprint of its public key, so it cannot claim another phone's ID
 * without that key. On first contact, users must compare IDs to rule out an impostor.
 */
object SecureChannel {
    private const val ALIAS = "nexsorex_identity"

    private fun keyStore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun fingerprint(key: PublicKey): String =
        MessageDigest.getInstance("SHA-256").digest(key.encoded)
            .take(8).joinToString("") { "%02x".format(it) }

    /** This phone's ID. Creates the key pair on first use. */
    @Synchronized
    fun myId(): String {
        if (!keyStore().containsAlias(ALIAS)) {
            val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                .setDigests(
                    KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256,
                    KeyProperties.DIGEST_SHA384, KeyProperties.DIGEST_SHA512
                )
                .build()
            KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore")
                .apply { initialize(spec) }
                .generateKeyPair()
        }
        return fingerprint(keyStore().getCertificate(ALIAS).publicKey)
    }

    fun deleteKey() = keyStore().deleteEntry(ALIAS)

    /** Certificates are self-signed. Identity comes from the key fingerprint, not an authority. */
    private val trust = object : X509TrustManager {
        private fun check(chain: Array<out X509Certificate>?) {
            if (chain.isNullOrEmpty()) throw CertificateException("No certificate")
        }
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = check(chain)
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = check(chain)
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    /** Blocking. Returns the encrypted socket and the other phone's ID. */
    fun wrap(plain: Socket, isServer: Boolean): Pair<SSLSocket, String> {
        myId()
        val keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        keys.init(keyStore(), null)
        val context = SSLContext.getInstance("TLS")
        context.init(keys.keyManagers, arrayOf(trust), null)
        val tls = context.socketFactory
            .createSocket(plain, plain.inetAddress.hostAddress, plain.port, true) as SSLSocket
        tls.useClientMode = !isServer
        if (isServer) tls.needClientAuth = true
        tls.startHandshake()
        return tls to fingerprint(tls.session.peerCertificates.first().publicKey)
    }
}
