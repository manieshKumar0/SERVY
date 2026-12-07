package com.example.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec

/**
 * Cryptographic passcode hashing (PBKDF2-HMAC-SHA256) and device-local
 * Android Keystore wrapping so passcodes are never stored in plaintext.
 */
object PasscodeSecurity {

    private const val KEY_ALIAS = "servy_local_pin_wrap_v1"
    private const val PBKDF2_ITERATIONS = 100_000
    private const val PBKDF2_BITS = 256
    private val rng = SecureRandom()

    fun generateRandomPin(digits: Int = 6): String {
        val len = digits.coerceIn(6, 12)
        return buildString(len) {
            repeat(len) {
                append(('0'.code + rng.nextInt(10)).toChar())
            }
        }
    }

    fun generateSaltHex(byteCount: Int = 16): String {
        val bytes = ByteArray(byteCount)
        rng.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun hashPasscode(passcode: String, saltHex: String): String {
        val salt = hexToBytes(saltHex)
        val derived = runCatching {
            val spec = PBEKeySpec(passcode.toCharArray(), salt, PBKDF2_ITERATIONS, PBKDF2_BITS)
            try {
                SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            } finally {
                spec.clearPassword()
            }
        }.getOrElse {
            val md = MessageDigest.getInstance("SHA-256")
            md.update(salt)
            md.digest(passcode.toByteArray(Charsets.UTF_8))
        }
        return derived.joinToString("") { "%02x".format(it) }
    }

    fun verifyPasscode(candidate: String, expectedHashHex: String, saltHex: String): Boolean {
        if (candidate.isEmpty() || expectedHashHex.isEmpty() || saltHex.isEmpty()) return false
        val actual = hexToBytes(hashPasscode(candidate, saltHex))
        val expected = hexToBytes(expectedHashHex)
        if (actual.isEmpty() || actual.size != expected.size) return false
        return MessageDigest.isEqual(actual, expected)
    }

    fun sealForLocalDisplay(plaintext: String): String? {
        if (plaintext.isEmpty()) return null
        return runCatching {
            val key = getOrCreateKeystoreKey() ?: return@runCatching null
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv
            val ct = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
            val combined = ByteArray(1 + iv.size + ct.size)
            combined[0] = iv.size.toByte()
            System.arraycopy(iv, 0, combined, 1, iv.size)
            System.arraycopy(ct, 0, combined, 1 + iv.size, ct.size)
            Base64.encodeToString(combined, Base64.NO_WRAP)
        }.getOrNull()
    }

    fun unsealForLocalDisplay(sealed: String?): String? {
        if (sealed.isNullOrBlank()) return null
        return runCatching {
            val combined = Base64.decode(sealed, Base64.NO_WRAP)
            if (combined.size < 14) return@runCatching null
            val ivLen = combined[0].toInt() and 0xFF
            if (ivLen < 8 || combined.size <= 1 + ivLen) return@runCatching null
            val iv = combined.copyOfRange(1, 1 + ivLen)
            val ct = combined.copyOfRange(1 + ivLen, combined.size)
            val key = getExistingKeystoreKey() ?: return@runCatching null
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            String(cipher.doFinal(ct), Charsets.UTF_8)
        }.getOrNull()
    }

    private fun getExistingKeystoreKey(): SecretKey? {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return ks.getKey(KEY_ALIAS, null) as? SecretKey
    }

    private fun getOrCreateKeystoreKey(): SecretKey? {
        getExistingKeystoreKey()?.let { return it }
        val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGen.init(spec)
        return keyGen.generateKey()
    }

    private fun hexToBytes(hex: String): ByteArray {
        if (hex.length % 2 != 0) return ByteArray(0)
        return ByteArray(hex.length / 2) { idx ->
            val hi = hex[idx * 2].digitToIntOrNull(16) ?: return ByteArray(0)
            val lo = hex[idx * 2 + 1].digitToIntOrNull(16) ?: return ByteArray(0)
            ((hi shl 4) or lo).toByte()
        }
    }
}
