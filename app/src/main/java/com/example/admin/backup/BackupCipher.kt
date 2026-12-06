package com.example.admin.backup

import java.io.InputStream
import java.io.OutputStream
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.CipherOutputStream
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Version 1 envelope: 8 byte magic, 16 byte salt, 12 byte IV, AES-GCM ciphertext and tag.
 * The complete header is authenticated. No plaintext is written to the destination.
 * A restore implementation must authenticate the complete file BEFORE applying any data.
 */
object BackupCipher {
    private val magic = byteArrayOf(83, 75, 66, 65, 67, 75, 1, 0)
    private const val iterations = 600_000
    private val random = SecureRandom()

    private fun cipher(password: CharArray, salt: ByteArray, iv: ByteArray, mode: Int): Cipher {
        require(password.size >= 12) { "Use a backup password of at least 12 characters" }
        val spec = PBEKeySpec(password, salt, iterations, 256)
        val key = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        return try {
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
                updateAAD(magic + salt + iv)
            }
        } finally {
            key.fill(0)
        }
    }

    fun encrypt(destination: OutputStream, password: CharArray, writePlaintext: (OutputStream) -> Unit) {
        val salt = ByteArray(16).also { random.nextBytes(it) }
        val iv = ByteArray(12).also { random.nextBytes(it) }
        val encryption = cipher(password, salt, iv, Cipher.ENCRYPT_MODE)
        destination.write(magic + salt + iv)
        CipherOutputStream(destination, encryption).use(writePlaintext)
    }

    // Bounded preview only. Never return unauthenticated plaintext to a restore caller.
    fun decryptVerified(source: InputStream, password: CharArray, maxBytes: Int = 16 * 1024 * 1024): ByteArray {
        require(maxBytes in 1..(64 * 1024 * 1024))
        val input = java.io.DataInputStream(source)
        val header = ByteArray(magic.size).also { input.readFully(it) }
        require(header.contentEquals(magic)) { "Unsupported backup format" }
        val salt = ByteArray(16).also { input.readFully(it) }
        val iv = ByteArray(12).also { input.readFully(it) }
        val encrypted = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            require(encrypted.size().toLong() + count <= maxBytes.toLong() + 16L) { "Backup exceeds preview size limit" }
            encrypted.write(buffer, 0, count)
        }
        val verified = cipher(password, salt, iv, Cipher.DECRYPT_MODE).doFinal(encrypted.toByteArray())
        require(verified.size <= maxBytes)
        return verified
    }
}
