package com.manihq.docmind

import android.app.Application
import androidx.work.Configuration
import com.manihq.docmind.data.di.dataModule
import com.manihq.docmind.data.work.DocMindWorkerFactory
import com.manihq.docmind.di.appModule
import org.koin.android.ext.android.get
import org.koin.android.ext.koin.androidContext
import org.koin.android.ext.koin.androidLogger
import org.koin.core.context.startKoin
import org.koin.core.logger.Level
import timber.log.Timber

class DocMindApplication : Application(), Configuration.Provider {
    override fun onCreate() {
        super.onCreate()
        // Debug-only logging. Document contents are never logged (see docs/PRIVACY.md).
        if (BuildConfig.DEBUG) Timber.plant(Timber.DebugTree())
        startKoin {
            androidLogger(if (BuildConfig.DEBUG) Level.INFO else Level.ERROR)
            androidContext(this@DocMindApplication)
            modules(dataModule, appModule)
        }
    }

    /** WorkManager is initialised on demand with a factory that injects the ingestion pipeline. */
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(get<DocMindWorkerFactory>())
            .setMinimumLoggingLevel(if (BuildConfig.DEBUG) android.util.Log.INFO else android.util.Log.ERROR)
            .build()
}
