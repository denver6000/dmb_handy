package com.dmballesteros.dmbhandy.navigation

import kotlinx.serialization.Serializable

@Serializable
data object HomeRoute

/** Adds a printer when [profileId] is [NEW_PROFILE], otherwise edits that one. */
@Serializable
data class EditPrinterRoute(val profileId: Long = NEW_PROFILE)

@Serializable
data class PrinterRoute(val profileId: Long)

const val NEW_PROFILE = 0L
