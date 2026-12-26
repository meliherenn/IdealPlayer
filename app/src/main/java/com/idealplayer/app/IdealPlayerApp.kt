package com.idealplayer.app

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import coil.Coil
import com.idealplayer.app.core.common.buildIdealPlayerImageLoader
import com.idealplayer.app.core.security.ParentalControlManager
import com.idealplayer.app.core.worker.SecretMigrationWorker
import dagger.hilt.android.HiltAndroidApp
import okhttp3.OkHttpClient
import timber.log.Timber
import javax.inject.Inject

@HiltAndroidApp
class IdealPlayerApp : Application(), Configuration.Provider {

    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var okHttpClient: OkHttpClient
    @Inject lateinit var parentalControl: ParentalControlManager
    @Inject lateinit var healthLog: com.idealplayer.app.core.diagnostics.AppHealthLog
    @Inject lateinit var watchNextMaintenance: com.idealplayer.app.core.tv.WatchNextMaintenance

    private val appScope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default
    )

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .setMinimumLoggingLevel(
                if (BuildConfig.DEBUG) android.util.Log.DEBUG else android.util.Log.WARN
            )
            .build()

    override fun onCreate() {
        super.onCreate()
        healthLog.install()
        if (BuildConfig.DEBUG || BuildConfig.DIAGNOSTIC_LOGS) {
            Timber.plant(Timber.DebugTree())
        }
        // Initialize Coil with disk cache (100MB) and memory cache
        Coil.setImageLoader { buildIdealPlayerImageLoader(this, okHttpClient) }
        SecretMigrationWorker.enqueue(this)
        // The first catalog query waits on the parental policy; pay the Keystore cost in the background.
        Thread({ parentalControl.prewarm() }, "parental-prewarm").start()
        // TV home screen cards follow settings/parental state; a no-op on phones.
        watchNextMaintenance.start(appScope)
    }
}
