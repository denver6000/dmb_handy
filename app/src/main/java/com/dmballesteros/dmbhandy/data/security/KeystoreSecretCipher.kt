package com.dmballesteros.dmbhandy.data.security

import javax.inject.Inject

/**
 * AES-256-GCM with a key that stays inside Android Keystore.
 *
 * Stored format: [12-byte IV][ciphertext + 16-byte tag]
 */
class KeystoreSecretCipher @Inject constructor() : SecretCipher {

    override fun encrypt(plainText: String): ByteArray =
        TODO("Encrypt with a new IV, then put the IV in front of the result")

    override fun decrypt(encrypted: ByteArray): String =
        TODO("Split off the IV, then decrypt the rest")
}
