package com.dmballesteros.dmbhandy.di

import android.content.Context
import androidx.room.Room
import com.dmballesteros.dmbhandy.data.AppDatabase
import com.dmballesteros.dmbhandy.data.profile.ProfileDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** Things Hilt can't construct by itself, so we show it how. */
@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, "dmbhandy.db").build()

    @Provides
    fun provideProfileDao(database: AppDatabase): ProfileDao = database.profileDao()
}
