package com.dmballesteros.dmbhandy.data.profile

enum class ProfileField { Name, Host, Serial, AccessCode }

/**
 * Returns the fields that are not valid; an empty set means the profile can be saved.
 *
 * - Name: not blank
 * - Host: not blank, no spaces, no http:// or port
 * - Serial: 15 letters or digits
 * - Access code: exactly 8 characters, or blank when [isEditing] to keep the saved one
 */
fun findInvalidFields(
    name: String,
    host: String,
    serial: String,
    accessCode: String,
    isEditing: Boolean,
): Set<ProfileField> = TODO("Check each field against the rules above")
