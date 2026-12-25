package com.dmballesteros.dmbhandy.data.profile

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** One row in the database. Not a data class, because ByteArray compares by reference. */
@Entity(
    tableName = "printer_profiles",
    indices = [Index(value = ["serial"], unique = true)],
)
class PrinterProfileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val host: String,
    val serial: String,
    val encryptedAccessCode: ByteArray,
)
