package com.financecontroller.core.network

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.inject.Inject
import javax.inject.Singleton

/** Holds the pre-shared sync key, wrapped by an Android KeyStore key. */
@Singleton
class SyncSecretStore @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs = context.getSharedPreferences("sync_secret", Context.MODE_PRIVATE)

    @Synchronized
    fun key(): ByteArray? {
        val wrapped = prefs.getString(KEY_WRAPPED, null) ?: return null
        val iv = prefs.getString(KEY_IV, null) ?: return null
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, wrappingKey(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
            cipher.doFinal(Base64.decode(wrapped, Base64.NO_WRAP))
        }.getOrNull()
    }

    @Synchronized
    fun store(key: ByteArray) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, wrappingKey())
        val wrapped = cipher.doFinal(key)
        prefs.edit()
            .putString(KEY_WRAPPED, Base64.encodeToString(wrapped, Base64.NO_WRAP))
            .putString(KEY_IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .commit()
    }

    @Synchronized
    fun clear() {
        prefs.edit().clear().commit()
    }

    fun generate(): ByteArray = ByteArray(SyncCrypto.KEY_BYTES).also { SecureRandom().nextBytes(it) }

    private fun wrappingKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val KEY_WRAPPED = "wrapped_key"
        const val KEY_IV = "wrapped_iv"
        const val ALIAS = "finance_sync_wrap_key"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}

/**
 * AES-256-GCM envelope with the pre-shared key. A message that decrypts proves the sender holds
 * the key; the response is bound to the request nonce, so the client authenticates the server too.
 */
class SyncCrypto(key: ByteArray) {

    private val secretKey = SecretKeySpec(key, "AES")
    private val random = SecureRandom()

    /** Returns nonce (12 bytes) followed by ciphertext and tag. */
    fun seal(plain: ByteArray, aad: ByteArray): ByteArray {
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(aad)
        return nonce + cipher.doFinal(plain)
    }

    /** Null when the message was not produced with the same key and associated data. */
    fun open(sealed: ByteArray, aad: ByteArray): ByteArray? {
        if (sealed.size <= NONCE_BYTES) return null
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(TAG_BITS, sealed, 0, NONCE_BYTES))
            cipher.updateAAD(aad)
            cipher.doFinal(sealed, NONCE_BYTES, sealed.size - NONCE_BYTES)
        }.getOrNull()
    }

    companion object {
        const val KEY_BYTES = 32
        const val NONCE_BYTES = 12
        private const val TAG_BITS = 128
        private const val TRANSFORMATION = "AES/GCM/NoPadding"

        val REQUEST_AAD: ByteArray = "fcsync1/request".toByteArray(Charsets.US_ASCII)

        fun responseAad(requestEnvelope: ByteArray): ByteArray =
            "fcsync1/response/".toByteArray(Charsets.US_ASCII) + requestEnvelope.copyOfRange(0, NONCE_BYTES)
    }
}
