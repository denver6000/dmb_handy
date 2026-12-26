package com.dmballesteros.dmbhandy.data.mqtt

import java.io.IOException

/** Why a connection could not be made or ended. */
sealed class MqttFailure(message: String, cause: Throwable? = null) : IOException(message, cause) {
    class Unreachable(cause: Throwable) : MqttFailure("Can't reach the server", cause)

    /** The certificate was not signed by the CA we trust. */
    class UntrustedCertificate(cause: Throwable) : MqttFailure("Untrusted certificate", cause)

    /** A genuine printer, but not the one we expected. */
    class WrongPrinter(val foundSerial: String?) : MqttFailure("The certificate names another printer")

    class LoginRefused(val resultCode: Int) : MqttFailure("Login refused with code $resultCode")

    /** The P1S does this instead of refusing when the access code is wrong. */
    class ClosedDuringLogin(cause: Throwable) : MqttFailure("Closed during login", cause)

    class SubscriptionRefused : MqttFailure("Subscription refused")

    /** The server sent something that isn't valid MQTT. */
    class InvalidPacket(cause: Throwable) : MqttFailure("Invalid packet", cause)

    class ConnectionLost(cause: Throwable) : MqttFailure("Connection lost", cause)
}
