package com.dmballesteros.dmbhandy.data.mqtt

import android.content.Context
import com.dmballesteros.dmbhandy.R
import com.dmballesteros.dmbhandy.data.files.FileSockets
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.inject.Inject
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory

private const val TIMEOUT_MILLIS = 10_000

/** Opens a TLS connection and proves that the other end is our printer. */
class PrinterTlsConnector @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : SocketConnector, FileSockets {
    private val socketFactory by lazy(::trustOnlyBambu)

    override fun connect(host: String, port: Int, serial: String): Socket = secure(open(host, port), host, port, serial)

    override fun open(host: String, port: Int): Socket {
        val raw = Socket()
        try {
            raw.connect(InetSocketAddress(host, port), TIMEOUT_MILLIS)
            raw.soTimeout = TIMEOUT_MILLIS
            return raw
        } catch (e: IOException) {
            raw.close()
            throw MqttFailure.Unreachable(e)
        }
    }

    override fun secure(raw: Socket, host: String, sessionPort: Int, serial: String): Socket {
        try {
            // Android looks up an earlier session by the address and port given here.
            val tls = socketFactory.createSocket(raw, host, sessionPort, true) as SSLSocket
            tls.startHandshake() // fails unless Bambu's CA signed the certificate

            // Any Bambu printer passes that check, so make sure it's this one. Android can't do it
            // for us: the serial is only in the old CN field, which its own name check ignores.
            val certificate = tls.session.peerCertificates.first() as X509Certificate
            val foundSerial = commonName(certificate.subjectX500Principal.name)
            if (foundSerial != serial) throw MqttFailure.WrongPrinter(foundSerial)
            return tls
        } catch (e: IOException) {
            raw.close()
            throw when (e) {
                is MqttFailure -> e
                is SSLHandshakeException -> MqttFailure.UntrustedCertificate(e)
                else -> MqttFailure.Unreachable(e)
            }
        }
    }

    /** Trusts Bambu's CA and nothing else, not even the phone's own list of CAs. */
    private fun trustOnlyBambu(): SSLSocketFactory {
        val ca = context.resources.openRawResource(R.raw.bbl_ca).use {
            CertificateFactory.getInstance("X.509").generateCertificate(it)
        }
        val trusted = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null)
            setCertificateEntry("bbl_ca", ca)
        }
        val trustManagers = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
            .apply { init(trusted) }
            .trustManagers
        return SSLContext.getInstance("TLS").apply { init(null, trustManagers, null) }.socketFactory
    }
}

// A comma or plus that isn't escaped with a backslash separates two fields.
private val FIELD_SEPARATOR = Regex("""(?<!\\)[,+]""")

/** Finds the CN in a certificate name such as `CN=01P00A...,O=BBL`. Null if there isn't exactly one. */
internal fun commonName(distinguishedName: String): String? =
    distinguishedName.split(FIELD_SEPARATOR)
        .filter { it.startsWith("CN=") }
        .singleOrNull()
        ?.removePrefix("CN=")
