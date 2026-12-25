package com.dmballesteros.dmbhandy.data.security

import java.security.GeneralSecurityException

interface Encrypter {
    fun encrypt(plainText: String): ByteArray

    /** Throws [GeneralSecurityException] if the bytes were changed or made with another key. */
    fun decrypt(stored: ByteArray): String
}
