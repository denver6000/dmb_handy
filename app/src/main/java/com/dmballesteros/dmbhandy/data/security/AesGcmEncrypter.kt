package com.dmballesteros.dmbhandy.data.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject

private const val KEYSTORE = "AndroidKeyStore"
private const val KEY_ALIAS = "printer_access_code"
private const val TRANSFORMATION = "AES/GCM/NoPadding"
private const val IV_BYTES = 12
private const val TAG_BITS = 128

/**
 * Encrypts with a key that is created and kept inside Android Keystore. We only get a handle to it.
 *
 * Stored format: [12-byte IV][ciphertext + 16-byte tag]
 */
open class AesGcmEncrypter @Inject constructor() : Encrypter {

    override fun encrypt(plainText: String): ByteArray {
        val plainBytes = plainText.toByteArray(Charsets.UTF_8)

        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key()) // also picks a new random IV
        val iv = cipher.iv
        val ciphertextAndTag = cipher.doFinal(plainBytes)

        return iv + ciphertextAndTag
    }

    override fun decrypt(stored: ByteArray): String {
        if (stored.size <= IV_BYTES) throw GeneralSecurityException("Too short to hold an IV and data")
        val iv = stored.copyOfRange(0, IV_BYTES)
        val ciphertextAndTag = stored.copyOfRange(IV_BYTES, stored.size)

        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, iv))
        val plainBytes = cipher.doFinal(ciphertextAndTag) // throws if the tag doesn't match

        return String(plainBytes, Charsets.UTF_8)
    }

    // Open so tests on the PC, which has no Android Keystore, can use an ordinary key.
    // Synchronized so two first-time calls can't each create a key and replace the other's.
    @Synchronized
    protected open fun key(): SecretKey = savedKey() ?: createKey()

    private fun savedKey(): SecretKey? {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        return keyStore.getKey(KEY_ALIAS, null) as SecretKey?
    }

    private fun createKey(): SecretKey {
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(spec)
        return generator.generateKey() // creates the key and saves it under KEY_ALIAS
    }
}
