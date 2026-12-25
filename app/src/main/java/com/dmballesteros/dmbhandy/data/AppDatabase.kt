package com.dmballesteros.dmbhandy.data

import androidx.room.Database
import androidx.room.RoomDatabase
import com.dmballesteros.dmbhandy.data.profile.PrinterProfileEntity
import com.dmballesteros.dmbhandy.data.profile.ProfileDao

@Database(entities = [PrinterProfileEntity::class], version = 1)
abstract class AppDatabase : RoomDatabase() {
    abstract fun profileDao(): ProfileDao
}
