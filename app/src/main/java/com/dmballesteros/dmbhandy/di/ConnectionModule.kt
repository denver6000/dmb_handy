package com.dmballesteros.dmbhandy.di

import com.dmballesteros.dmbhandy.data.camera.WatchCamera
import com.dmballesteros.dmbhandy.data.camera.cameraPictures
import com.dmballesteros.dmbhandy.data.mqtt.Connect
import com.dmballesteros.dmbhandy.data.mqtt.SocketConnector
import com.dmballesteros.dmbhandy.data.mqtt.connection
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** Hilt can't inject plain functions, so this wraps them in types it can look up. */
@Module
@InstallIn(SingletonComponent::class)
object ConnectionModule {
    @Provides
    fun provideConnect(openSocket: SocketConnector) = Connect { target, outgoing, onTrace ->
        connection(target, outgoing, onTrace, openSocket)
    }

    @Provides
    fun provideWatchCamera(openSocket: SocketConnector) = WatchCamera { target, onTrace ->
        cameraPictures(target, onTrace, openSocket)
    }
}
