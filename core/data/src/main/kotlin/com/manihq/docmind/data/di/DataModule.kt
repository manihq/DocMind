package com.manihq.docmind.data.di

import com.manihq.docmind.data.settings.DataStoreSettingsRepository
import com.manihq.docmind.domain.repository.SettingsRepository
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

/** Data-layer bindings. Grows phase by phase (database, ingestion, AI providers). */
val dataModule = module {
    single<SettingsRepository> { DataStoreSettingsRepository(androidContext()) }
}
