package com.auraline.app.di

import android.content.Context
import com.auraline.app.audio.NativeEngineBridge
import com.auraline.core.data.AudioRepositoryImpl
import com.auraline.core.domain.AudioRepository
import java.util.concurrent.Executors
import java.util.concurrent.Future

/**
 * Contenedor mínimo. Una única instancia del repositorio para que la actividad, el
 * servicio y los receivers compartan el mismo motor de audio.
 */
object AuraLineModule {

    @Volatile
    private var instance: AudioRepository? = null
    private val bootstrapExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "auraline-bootstrap").apply { isDaemon = true }
    }
    @Volatile
    private var bootstrap: Future<*>? = null

    fun warmUp(context: Context) {
        synchronized(this) {
            if (bootstrap != null) return
            val appContext = context.applicationContext
            bootstrap = bootstrapExecutor.submit {
                repository(appContext)
                NativeEngineBridge.initialize(appContext)
            }
        }
    }

    fun awaitRepository(context: Context): AudioRepository {
        bootstrap?.get()
        return repository(context)
    }

    fun repository(context: Context): AudioRepository {
        return instance ?: synchronized(this) {
            instance ?: AudioRepositoryImpl(context.applicationContext).also { instance = it }
        }
    }
}
