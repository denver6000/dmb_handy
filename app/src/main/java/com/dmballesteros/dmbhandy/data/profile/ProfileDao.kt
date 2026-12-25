package com.dmballesteros.dmbhandy.data.profile

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/** insert and update throw SQLiteConstraintException when the serial is already saved. */
@Dao
interface ProfileDao {
    @Query("SELECT * FROM printer_profiles ORDER BY name COLLATE NOCASE")
    fun observeAll(): Flow<List<PrinterProfileEntity>>

    @Query("SELECT * FROM printer_profiles WHERE id = :id")
    suspend fun findById(id: Long): PrinterProfileEntity?

    @Insert
    suspend fun insert(profile: PrinterProfileEntity): Long

    @Update
    suspend fun update(profile: PrinterProfileEntity)

    @Query("DELETE FROM printer_profiles WHERE id = :id")
    suspend fun deleteById(id: Long)
}
