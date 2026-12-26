package com.dmballesteros.dmbhandy.di

import com.dmballesteros.dmbhandy.data.files.FileSockets
import com.dmballesteros.dmbhandy.data.mqtt.MqttClient
import com.dmballesteros.dmbhandy.data.mqtt.PrinterTlsConnector
import com.dmballesteros.dmbhandy.data.mqtt.SocketConnector
import com.dmballesteros.dmbhandy.data.mqtt.SocketMqttClient
import com.dmballesteros.dmbhandy.data.profile.PrinterProfileRepository
import com.dmballesteros.dmbhandy.data.profile.RoomPrinterProfileRepository
import com.dmballesteros.dmbhandy.data.security.AesGcmEncrypter
import com.dmballesteros.dmbhandy.data.security.Encrypter
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** Which implementation to use for each interface. Swap one here and nothing else changes. */
@Module
@InstallIn(SingletonComponent::class)
interface BindingsModule {
    @Binds
    @Singleton
    fun bindProfileRepository(impl: RoomPrinterProfileRepository): PrinterProfileRepository

    @Binds
    @Singleton
    fun bindEncrypter(impl: AesGcmEncrypter): Encrypter

    @Binds
    @Singleton
    fun bindMqttClient(impl: SocketMqttClient): MqttClient

    @Binds
    fun bindSocketConnector(impl: PrinterTlsConnector): SocketConnector

    @Binds
    fun bindFileSockets(impl: PrinterTlsConnector): FileSockets
}
