package com.nasdroid.auth.data.serverstore

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts and decrypts sensitive authentication credentials before they are persisted.
 */
internal interface CredentialCipher {
    fun encrypt(plaintext: String): String
    fun decrypt(storedValue: String): String
}

/**
 * [CredentialCipher] implementation using AES-256-GCM with randomized IVs.
 *
 * Legacy plaintext values (without the [VERSION_PREFIX] marker) are returned unchanged on
 * [decrypt] to allow transparent migration of existing database rows.
 */
internal class AesGcmCredentialCipher(
    private val secretKeyProvider: () -> SecretKey,
) : CredentialCipher {

    override fun encrypt(plaintext: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKeyProvider())
        val encryptedBytes = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val encodedIv = Base64.getEncoder().encodeToString(cipher.iv)
        val encodedCiphertext = Base64.getEncoder().encodeToString(encryptedBytes)
        return "$VERSION_PREFIX$encodedIv:$encodedCiphertext"
    }

    override fun decrypt(storedValue: String): String {
        if (!storedValue.startsWith(VERSION_PREFIX)) {
            return storedValue
        }
        val payload = storedValue.removePrefix(VERSION_PREFIX)
        val parts = payload.split(':')
        require(parts.size == PAYLOAD_PARTS) { "Malformed encrypted credential payload." }
        val initVector = Base64.getDecoder().decode(parts[0])
        val encryptedBytes = Base64.getDecoder().decode(parts[1])
        val cipher = Cipher.getInstance(TRANSFORMATION)
        val spec = GCMParameterSpec(GCM_TAG_LENGTH_BITS, initVector)
        cipher.init(Cipher.DECRYPT_MODE, secretKeyProvider(), spec)
        val plaintextBytes = cipher.doFinal(encryptedBytes)
        return String(plaintextBytes, Charsets.UTF_8)
    }

    companion object {
        internal const val VERSION_PREFIX = "enc:v1:"
        internal const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_LENGTH_BITS = 128
        private const val PAYLOAD_PARTS = 2
    }
}

/**
 * [CredentialCipher] backed by a lazy Android Keystore AES-256-GCM secret key.
 */
internal class AndroidKeyStoreCredentialCipher(
    private val keyAlias: String = DEFAULT_KEY_ALIAS,
) : CredentialCipher {

    private val delegate = AesGcmCredentialCipher(::getOrCreateSecretKey)

    override fun encrypt(plaintext: String): String = delegate.encrypt(plaintext)

    override fun decrypt(storedValue: String): String = delegate.decrypt(storedValue)

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply {
            load(null)
        }
        val existingEntry = keyStore.getEntry(keyAlias, null) as? KeyStore.SecretKeyEntry
        if (existingEntry != null) {
            return existingEntry.secretKey
        }
        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE,
        )
        val keyGenSpec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(KEY_SIZE_BITS)
            .build()
        keyGenerator.init(keyGenSpec)
        return keyGenerator.generateKey()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val DEFAULT_KEY_ALIAS = "nasdroid_server_credentials_v1"
        private const val KEY_SIZE_BITS = 256
    }
}
