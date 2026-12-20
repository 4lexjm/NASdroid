package com.nasdroid.auth.data.serverstore

import java.security.GeneralSecurityException
import java.util.Base64
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class AesGcmCredentialCipherTest {

    private lateinit var secretKey: SecretKey
    private lateinit var cipher: AesGcmCredentialCipher

    @BeforeTest
    fun setUp() {
        val generator = KeyGenerator.getInstance("AES")
        generator.init(256)
        secretKey = generator.generateKey()
        cipher = AesGcmCredentialCipher { secretKey }
    }

    @Test
    fun `encrypt and decrypt round-trips ascii and unicode credentials`() {
        val secrets = listOf(
            "1-abcdefghijklmnopqrstuvwxyz0123456789",
            "p@ssw0rd! with spaces & émojis 🔐",
            "",
        )
        secrets.forEach { secret ->
            val encrypted = cipher.encrypt(secret)
            assertTrue(encrypted.startsWith(AesGcmCredentialCipher.VERSION_PREFIX))
            assertEquals(secret, cipher.decrypt(encrypted))
        }
    }

    @Test
    fun `encrypt produces unique ciphertext per call and hides plaintext`() {
        val plaintext = "super-secret-api-key-12345"
        val first = cipher.encrypt(plaintext)
        val second = cipher.encrypt(plaintext)

        assertNotEquals(first, second)
        assertFalse(first.contains(plaintext))
        assertFalse(second.contains(plaintext))
        assertEquals(plaintext, cipher.decrypt(first))
        assertEquals(plaintext, cipher.decrypt(second))
    }

    @Test
    fun `decrypt returns legacy plaintext value unchanged`() {
        val legacy = "plain-legacy-api-key"
        assertEquals(legacy, cipher.decrypt(legacy))
    }

    @Test
    fun `decrypt throws GeneralSecurityException when ciphertext is tampered`() {
        val encrypted = cipher.encrypt("sensitive-password")
        val payloadParts = encrypted.removePrefix(AesGcmCredentialCipher.VERSION_PREFIX).split(':')
        val ciphertextBytes = Base64.getDecoder().decode(payloadParts[1])
        ciphertextBytes[0] = (ciphertextBytes[0].toInt() xor 0xFF).toByte()
        val tampered = "${AesGcmCredentialCipher.VERSION_PREFIX}${payloadParts[0]}:" +
            Base64.getEncoder().encodeToString(ciphertextBytes)

        assertFailsWith<GeneralSecurityException> {
            cipher.decrypt(tampered)
        }
    }

    @Test
    fun `decrypt throws IllegalArgumentException for malformed versioned payload`() {
        assertFailsWith<IllegalArgumentException> {
            cipher.decrypt("${AesGcmCredentialCipher.VERSION_PREFIX}onlyonepart")
        }
    }
}
