package com.dmballesteros.dmbhandy.di

import android.content.Context
import com.dmballesteros.dmbhandy.data.camera.WatchCamera
import com.dmballesteros.dmbhandy.data.camera.cameraPictures
import com.dmballesteros.dmbhandy.data.files.DownloadFile
import com.dmballesteros.dmbhandy.data.files.FileSockets
import com.dmballesteros.dmbhandy.data.files.downloadFile
import com.dmballesteros.dmbhandy.data.mqtt.Connect
import com.dmballesteros.dmbhandy.data.mqtt.SocketConnector
import com.dmballesteros.dmbhandy.data.mqtt.connection
import com.dmballesteros.dmbhandy.data.printer.TempFiles
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File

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

    @Provides
    fun provideDownloadFile(sockets: FileSockets) = DownloadFile { target, paths, into, onTrace ->
        downloadFile(target, paths, into, onTrace, sockets)
    }

    @Provides
    fun provideTempFiles(@ApplicationContext context: Context) = TempFiles { File.createTempFile("print", ".3mf", context.cacheDir) }
}
