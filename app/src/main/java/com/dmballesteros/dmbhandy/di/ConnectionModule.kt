package com.dmballesteros.dmbhandy.di

import com.dmballesteros.dmbhandy.data.mqtt.Connect
import com.dmballesteros.dmbhandy.data.mqtt.SocketConnector
import com.dmballesteros.dmbhandy.data.mqtt.connection
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** Hilt can't inject a plain function, so this wraps [connection] in a type it can look up. */
@Module
@InstallIn(SingletonComponent::class)
object ConnectionModule {
    @Provides
    fun provideConnect(openSocket: SocketConnector) = Connect { target, outgoing, onTrace ->
        connection(target, outgoing, onTrace, openSocket)
    }
}
