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
import com.manihq.docmind.domain.ingestion.IngestionPipeline
import com.manihq.docmind.domain.ingestion.ProcessingScheduler
import com.manihq.docmind.domain.ingestion.TextChunker
import com.manihq.docmind.domain.ingestion.TextExtractor
import com.manihq.docmind.data.ai.SettingsEmbeddingProviders
import com.manihq.docmind.data.db.toDomain
import com.manihq.docmind.data.network.createHttpClient
import com.manihq.docmind.data.vector.RoomVectorStore
import com.manihq.docmind.domain.vector.DocumentIndexer
import com.manihq.docmind.domain.vector.EmbeddingProviders
import com.manihq.docmind.domain.vector.HashingEmbeddingProvider
import com.manihq.docmind.domain.vector.KeywordIndex
import com.manihq.docmind.domain.vector.RemoteIndexStatus
import com.manihq.docmind.domain.vector.SearchDocumentsUseCase
import com.manihq.docmind.domain.vector.VectorStore
import com.manihq.docmind.data.ai.SettingsLlmProviders
import com.manihq.docmind.data.repository.RoomConversationRepository
import com.manihq.docmind.data.repository.RoomStudyRepository
import com.manihq.docmind.data.system.ConnectivityObserver
import com.manihq.docmind.data.system.PrivacyManager
import com.manihq.docmind.domain.repository.StudyRepository
import com.manihq.docmind.domain.study.StudyGenerator
import com.manihq.docmind.domain.ai.LlmProviders
import com.manihq.docmind.domain.rag.ContextBuilder
import com.manihq.docmind.domain.rag.RagChatUseCase
import com.manihq.docmind.domain.rag.Retriever
import com.manihq.docmind.domain.repository.ConversationRepository
import org.koin.android.ext.koin.androidContext
import timber.log.Timber
import org.koin.dsl.module

/** Data-layer bindings. [AiConfig] is provided by the app module (from BuildConfig). */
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
    single { IngestionPipeline(get(), get(), get(), get<DocumentIndexer>()) }
    single { DocMindWorkerFactory { get() } }
    single<ProcessingScheduler> { WorkManagerProcessingScheduler(WorkManager.getInstance(androidContext())) }

    // Embeddings & vector search
    single { createHttpClient() }
    single<VectorStore> { RoomVectorStore(get<DocMindDatabase>().embeddingDao()) }
    single<EmbeddingProviders> { SettingsEmbeddingProviders(HashingEmbeddingProvider(), get(), get(), get()) }
    single { DocumentIndexer(get(), get(), get()) { message -> Timber.w("Remote embeddings skipped: %s", message) } }
    single<KeywordIndex> {
        val dao = get<DocMindDatabase>().contentDao()
        KeywordIndex { query, documentId, limit -> dao.searchChunks(query, documentId, limit).map { it.toDomain() } }
    }
    single { SearchDocumentsUseCase(get(), get(), get(), get()) }
    single { RemoteIndexStatus(get(), get(), get()) }

    // RAG
    single<ConversationRepository> { RoomConversationRepository(get(), get(), get()) }
    single<LlmProviders> { SettingsLlmProviders(get(), get(), get()) }
    single { Retriever(get(), get()) }
    single { ContextBuilder() }
    single { RagChatUseCase(get(), get(), get(), get(), get(), get()) }

    // Study tools
    single<StudyRepository> { RoomStudyRepository(get()) }
    single { StudyGenerator(get(), get(), get(), get(), get()) }

    // System
    single { ConnectivityObserver(androidContext()) }
    single { PrivacyManager(get(), get(), get(), get(), get()) }
}
