package com.dmballesteros.dmbhandy.data.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import java.security.GeneralSecurityException
import javax.crypto.KeyGenerator

class AesGcmEncrypterTest {
    // An ordinary key made in memory. In the app, it comes from Android Keystore instead.
    private fun newEncrypter(): Encrypter {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        return object : AesGcmEncrypter() {
            override fun key() = key
        }
    }

    private val encrypter = newEncrypter()

    /** Put breakpoints in encrypt() and decrypt(), then debug this test. Uses a made-up code. */
    @Test
    fun `trace one round trip`() {
        val code = "12345678"
        val stored = encrypter.encrypt(code)
        val decrypted = encrypter.decrypt(stored)

        println("code        $code")
        println("code bytes  ${code.toByteArray().hex()}")
        println("IV          ${stored.copyOfRange(0, 12).hex()}")
        println("ciphertext  ${stored.copyOfRange(12, stored.size - 16).hex()}")
        println("tag         ${stored.copyOfRange(stored.size - 16, stored.size).hex()}")
        println("decrypted   $decrypted")

        assertEquals(36, stored.size)
        assertEquals(code, decrypted)
    }

    @Test
    fun `the same code encrypts differently each time`() =
        assertFalse(encrypter.encrypt("12345678").contentEquals(encrypter.encrypt("12345678")))

    @Test
    fun `changing any byte makes decryption fail`() {
        val stored = encrypter.encrypt("12345678")
        for (i in stored.indices) {
            val changed = stored.copyOf().also { it[i] = (it[i].toInt() xor 1).toByte() }
            assertThrows("byte $i", GeneralSecurityException::class.java) { encrypter.decrypt(changed) }
        }
    }

    @Test
    fun `another key cannot decrypt it`() {
        val stored = encrypter.encrypt("12345678")
        assertThrows(GeneralSecurityException::class.java) { newEncrypter().decrypt(stored) }
    }

    @Test
    fun `data that is too short fails cleanly`() {
        for (size in listOf(0, 12, 20)) {
            assertThrows("$size bytes", GeneralSecurityException::class.java) { encrypter.decrypt(ByteArray(size)) }
        }
    }

    private fun ByteArray.hex() = joinToString(" ") { "%02x".format(it) }
}
