package com.manihq.docmind.data.di

import com.manihq.docmind.data.db.DocMindDatabase
import com.manihq.docmind.data.ingestion.AndroidDocumentImporter
import com.manihq.docmind.data.repository.RoomDocumentRepository
import com.manihq.docmind.data.settings.DataStoreSettingsRepository
import com.manihq.docmind.data.storage.FileStorage
import com.manihq.docmind.domain.repository.DocumentImporter
import com.manihq.docmind.domain.repository.DocumentRepository
import com.manihq.docmind.domain.repository.SettingsRepository
import com.manihq.docmind.domain.util.Clock
import com.manihq.docmind.domain.util.IdGenerator
import com.manihq.docmind.domain.util.SystemClock
import com.manihq.docmind.domain.util.UuidIdGenerator
import androidx.work.WorkManager
import com.manihq.docmind.data.ingestion.AndroidTextExtractor
import com.manihq.docmind.data.work.DocMindWorkerFactory
import com.manihq.docmind.data.work.WorkManagerProcessingScheduler
import com.manihq.docmind.domain.ingestion.ChunkingConfig
import com.manihq.docmind.domain.ingestion.IndexingStep
import com.manihq.docmind.domain.ingestion.IngestionPipeline
import com.manihq.docmind.domain.ingestion.ProcessingScheduler
import com.manihq.docmind.domain.ingestion.TextChunker
import com.manihq.docmind.domain.ingestion.TextExtractor
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

/** Data-layer bindings. Grows phase by phase (ingestion, AI providers). */
val dataModule = module {
    single<Clock> { SystemClock }
    single<IdGenerator> { UuidIdGenerator }
    single<SettingsRepository> { DataStoreSettingsRepository(androidContext()) }
    single { DocMindDatabase.build(androidContext()) }
    single { FileStorage(androidContext()) }
    single<DocumentRepository> { RoomDocumentRepository(get(), get(), get()) }
    single<DocumentImporter> { AndroidDocumentImporter(androidContext().contentResolver, get(), get(), get(), get()) }

    // Ingestion
    single { ChunkingConfig() }
    single { TextChunker(get()) }
    single<TextExtractor> { AndroidTextExtractor(androidContext()) }
    single { IngestionPipeline(get(), get(), get(), getOrNull<IndexingStep>()) }
    single { DocMindWorkerFactory { get() } }
    single<ProcessingScheduler> { WorkManagerProcessingScheduler(WorkManager.getInstance(androidContext())) }
}
