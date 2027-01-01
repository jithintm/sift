package com.jithintm.sift.core

import com.google.crypto.tink.Aead
import com.google.crypto.tink.HybridDecrypt
import com.google.crypto.tink.HybridEncrypt
import com.google.crypto.tink.InsecureSecretKeyAccess
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.TinkProtoKeysetFormat
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.hybrid.HybridConfig
import java.security.MessageDigest
import java.security.SecureRandom

/** All key handling goes through Tink; nothing here is hand-made cryptography. */
object Crypto {
    init {
        AeadConfig.register()
        HybridConfig.register()
    }

    private const val AEAD = "AES256_GCM"
    private fun read(bytes: ByteArray) = TinkProtoKeysetFormat.parseKeyset(bytes, InsecureSecretKeyAccess.get())
    private fun write(handle: KeysetHandle) = TinkProtoKeysetFormat.serializeKeyset(handle, InsecureSecretKeyAccess.get())

    /** A new key for one profile. */
    fun newProfileKey(): ByteArray = write(KeysetHandle.generateNew(KeyTemplates.get(AEAD)))

    /** Adds a new main key; the old ones stay so that earlier data can still be read. */
    fun rotate(keyset: ByteArray): ByteArray = write(
        KeysetHandle.newBuilder(read(keyset))
            .addEntry(KeysetHandle.generateEntryFromParametersName(AEAD).withRandomId().makePrimary())
            .build())

    fun encrypt(keyset: ByteArray, plain: ByteArray, context: String): ByteArray =
        read(keyset).getPrimitive(RegistryConfiguration.get(), Aead::class.java).encrypt(plain, context.toByteArray())

    fun decrypt(keyset: ByteArray, locked: ByteArray, context: String): ByteArray =
        read(keyset).getPrimitive(RegistryConfiguration.get(), Aead::class.java).decrypt(locked, context.toByteArray())

    /** A phone's own key pair: the private half never leaves it. */
    fun newDeviceKey(): ByteArray = write(KeysetHandle.generateNew(KeyTemplates.get("ECIES_P256_HKDF_HMAC_SHA256_AES128_GCM")))

    fun publicKey(device: ByteArray): ByteArray = TinkProtoKeysetFormat.serializeKeysetWithoutSecret(read(device).publicKeysetHandle)

    fun wrap(publicKey: ByteArray, secret: ByteArray, context: String): ByteArray =
        TinkProtoKeysetFormat.parseKeysetWithoutSecret(publicKey)
            .getPrimitive(RegistryConfiguration.get(), HybridEncrypt::class.java).encrypt(secret, context.toByteArray())

    fun unwrap(device: ByteArray, wrapped: ByteArray, context: String): ByteArray =
        read(device).getPrimitive(RegistryConfiguration.get(), HybridDecrypt::class.java).decrypt(wrapped, context.toByteArray())

    /** Shown on both phones so a person can check they are allowing the right one. */
    fun checkCode(publicKey: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(publicKey).take(3).joinToString("") { "%02X".format(it) }

    private const val LETTERS = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"

    /** 28 characters from 31: about 138 bits. */
    fun recoveryCode(): String {
        val random = SecureRandom()
        return (1..28).map { LETTERS[random.nextInt(LETTERS.length)] }.joinToString("").chunked(4).joinToString("-")
    }

    fun cleanCode(typed: String): String = typed.uppercase().filter { it in LETTERS }.chunked(4).joinToString("-")
}
