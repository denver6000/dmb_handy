package com.dmballesteros.dmbhandy.data.security

import java.security.GeneralSecurityException

interface SecretCipher {
    fun encrypt(plainText: String): ByteArray

    /** Throws [GeneralSecurityException] if the bytes were changed or the key is gone. */
    fun decrypt(encrypted: ByteArray): String
}
