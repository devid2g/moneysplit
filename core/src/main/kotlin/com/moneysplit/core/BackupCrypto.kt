package com.moneysplit.core

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

object BackupCrypto {
    private val MAGIC = "MSENC1".toByteArray(Charsets.US_ASCII)
    private const val SALT_SIZE = 16
    private const val IV_SIZE = 12
    private const val TAG_BITS = 128
    private const val TAG_BYTES = 16
    private const val PBKDF2_ITERATIONS = 100_000
    private const val KEY_BYTES = 32
    const val MIN_PASSPHRASE_LENGTH = 6

    private val random = SecureRandom()

    fun isEncryptedBackup(bytes: ByteArray): Boolean {
        if (bytes.size < MAGIC.size) return false
        for (i in MAGIC.indices) {
            if (bytes[i] != MAGIC[i]) return false
        }
        return true
    }

    fun encryptBackup(plainBytes: ByteArray, passphrase: String): ByteArray {
        if (passphrase.length < MIN_PASSPHRASE_LENGTH) {
            throw IllegalArgumentException("La password deve avere almeno $MIN_PASSPHRASE_LENGTH caratteri.")
        }
        val salt = ByteArray(SALT_SIZE).also { random.nextBytes(it) }
        val iv = ByteArray(IV_SIZE).also { random.nextBytes(it) }
        val key = pbkdf2HmacSha256(passphrase.toByteArray(Charsets.UTF_8), salt, PBKDF2_ITERATIONS, KEY_BYTES)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
        val cipherBytes = cipher.doFinal(plainBytes)

        val out = ByteArray(MAGIC.size + SALT_SIZE + IV_SIZE + cipherBytes.size)
        var offset = 0
        System.arraycopy(MAGIC, 0, out, offset, MAGIC.size); offset += MAGIC.size
        System.arraycopy(salt, 0, out, offset, SALT_SIZE); offset += SALT_SIZE
        System.arraycopy(iv, 0, out, offset, IV_SIZE); offset += IV_SIZE
        System.arraycopy(cipherBytes, 0, out, offset, cipherBytes.size)
        return out
    }

    fun decryptBackup(encryptedBytes: ByteArray, passphrase: String): ByteArray {
        val minLen = MAGIC.size + SALT_SIZE + IV_SIZE + TAG_BYTES + 1
        if (!isEncryptedBackup(encryptedBytes) || encryptedBytes.size < minLen) {
            throw IllegalArgumentException("File di backup cifrato non valido o corrotto.")
        }
        if (passphrase.isEmpty()) {
            throw IllegalArgumentException("Inserisci la password del backup.")
        }
        var offset = MAGIC.size
        val salt = encryptedBytes.copyOfRange(offset, offset + SALT_SIZE); offset += SALT_SIZE
        val iv = encryptedBytes.copyOfRange(offset, offset + IV_SIZE); offset += IV_SIZE
        val cipherBytes = encryptedBytes.copyOfRange(offset, encryptedBytes.size)

        return try {
            val key = pbkdf2HmacSha256(passphrase.toByteArray(Charsets.UTF_8), salt, PBKDF2_ITERATIONS, KEY_BYTES)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
            cipher.doFinal(cipherBytes)
        } catch (e: Exception) {
            throw IllegalArgumentException("Password errata o file di backup corrotto.", e)
        }
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            val v = b.toInt() and 0xFF
            sb.append("0123456789abcdef"[v ushr 4])
            sb.append("0123456789abcdef"[v and 0x0F])
        }
        return sb.toString()
    }

    // RFC 2898 PBKDF2-HMAC-SHA256 using HmacSHA256 directly (works identically on Android API 24+ and JVM)
    internal fun pbkdf2HmacSha256(
        password: ByteArray,
        salt: ByteArray,
        iterations: Int,
        keyBytes: Int
    ): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(password, "HmacSHA256"))
        val hashLen = mac.macLength
        val blockCount = (keyBytes + hashLen - 1) / hashLen
        val out = ByteArray(blockCount * hashLen)
        val saltPlusIndex = ByteArray(salt.size + 4)
        System.arraycopy(salt, 0, saltPlusIndex, 0, salt.size)

        for (block in 1..blockCount) {
            saltPlusIndex[salt.size] = ((block ushr 24) and 0xFF).toByte()
            saltPlusIndex[salt.size + 1] = ((block ushr 16) and 0xFF).toByte()
            saltPlusIndex[salt.size + 2] = ((block ushr 8) and 0xFF).toByte()
            saltPlusIndex[salt.size + 3] = (block and 0xFF).toByte()

            var u = mac.doFinal(saltPlusIndex)
            val t = u.copyOf()
            for (iter in 2..iterations) {
                u = mac.doFinal(u)
                for (j in t.indices) {
                    t[j] = (t[j].toInt() xor u[j].toInt()).toByte()
                }
            }
            System.arraycopy(t, 0, out, (block - 1) * hashLen, hashLen)
        }
        return out.copyOf(keyBytes)
    }
}
