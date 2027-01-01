package com.jithintm.sift.core

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Password-locks a profile file before it leaves the app. */
object Vault {
    private val magic = "SIF1".toByteArray()

    private fun cipher(mode: Int, password: String, salt: ByteArray, iv: ByteArray): Cipher {
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(password.toCharArray(), salt, 210_000, 256)).encoded
        return Cipher.getInstance("AES/GCM/NoPadding").apply { init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv)) }
    }

    fun lock(plain: ByteArray, password: String): ByteArray {
        val random = SecureRandom()
        val salt = ByteArray(16).also(random::nextBytes)
        val iv = ByteArray(12).also(random::nextBytes)
        return magic + salt + iv + cipher(Cipher.ENCRYPT_MODE, password, salt, iv).doFinal(plain)
    }

    /** Null when the password is wrong or the file isn't one of ours. */
    fun open(locked: ByteArray, password: String): ByteArray? {
        if (locked.size < 48 || !locked.copyOfRange(0, 4).contentEquals(magic)) return null
        return runCatching {
            cipher(Cipher.DECRYPT_MODE, password, locked.copyOfRange(4, 20), locked.copyOfRange(20, 32))
                .doFinal(locked, 32, locked.size - 32)
        }.getOrNull()
    }
}
