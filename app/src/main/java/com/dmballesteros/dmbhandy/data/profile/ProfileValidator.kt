package com.dmballesteros.dmbhandy.data.profile

enum class ProfileField { Name, Host, Serial, AccessCode }

private const val ACCESS_CODE_LENGTH = 8

private val SERIAL = Regex("[A-Za-z0-9]{15}")

/** Four numbers from 0 to 255, separated by dots. */
private val IPV4 = Regex("""((25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)(\.(?!$)|$)){4}""")

/** Words of letters, digits and inner hyphens, separated by dots, such as printer.local */
private val HOST_NAME = Regex("""[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?(\.[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?)*""")

/**
 * Returns the fields that are not valid; an empty set means the profile can be saved.
 * Spaces around a value count as part of it, so trim the input first.
 *
 * - Name: not blank
 * - Host: an IPv4 address or host name, without http:// or a port
 * - Serial: 15 letters or digits
 * - Access code: exactly 8 characters, or blank when [isEditing] to keep the saved one
 */
fun findInvalidFields(
    name: String,
    host: String,
    serial: String,
    accessCode: String,
    isEditing: Boolean,
): Set<ProfileField> = buildSet {
    if (name.isBlank()) add(ProfileField.Name)
    if (!isValidHost(host)) add(ProfileField.Host)
    if (!SERIAL.matches(serial)) add(ProfileField.Serial)
    if (!isValidAccessCode(accessCode, isEditing)) add(ProfileField.AccessCode)
}

private fun isValidHost(host: String): Boolean {
    // Without this, a mistyped address like 10.66.0.999 would pass as a host name.
    val looksLikeAddress = host.all { it in '0'..'9' || it == '.' }
    return if (looksLikeAddress) IPV4.matches(host) else HOST_NAME.matches(host)
}

private fun isValidAccessCode(accessCode: String, isEditing: Boolean): Boolean =
    if (accessCode.isBlank()) isEditing else accessCode.length == ACCESS_CODE_LENGTH
