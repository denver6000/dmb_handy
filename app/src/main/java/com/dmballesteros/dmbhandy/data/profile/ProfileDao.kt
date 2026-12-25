package com.dmballesteros.dmbhandy.data.profile

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/** insert and update change nothing when another row already has the serial. */
@Dao
interface ProfileDao {
    @Query("SELECT * FROM printer_profiles ORDER BY name COLLATE NOCASE")
    fun observeAll(): Flow<List<PrinterProfileEntity>>

    @Query("SELECT * FROM printer_profiles WHERE id = :id")
    suspend fun findById(id: Long): PrinterProfileEntity?

    /** Returns the new id, or -1 if the serial is already saved. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(profile: PrinterProfileEntity): Long

    /** Returns how many rows changed: 1, or 0 if the serial belongs to another row. */
    @Update(onConflict = OnConflictStrategy.IGNORE)
    suspend fun update(profile: PrinterProfileEntity): Int

    @Query("DELETE FROM printer_profiles WHERE id = :id")
    suspend fun deleteById(id: Long)
}
