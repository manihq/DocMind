package com.manihq.docmind.data.system

import com.manihq.docmind.domain.ingestion.ProcessingScheduler
import com.manihq.docmind.domain.repository.ConversationRepository
import com.manihq.docmind.domain.repository.DocumentRepository
import com.manihq.docmind.domain.repository.SettingsRepository
import com.manihq.docmind.domain.util.Outcome
import com.manihq.docmind.domain.vector.VectorStore
import kotlinx.coroutines.flow.first

/** Local data controls shown in Settings. Everything DocMind stores lives in app-private storage on this device. */
class PrivacyManager(
    private val documents: DocumentRepository,
    private val conversations: ConversationRepository,
    private val scheduler: ProcessingScheduler,
    private val settings: SettingsRepository,
    private val vectors: VectorStore,
) {
    suspend fun storageBytes(): Long = documents.storageBytes()

    suspend fun clearChatHistory() = conversations.deleteAll()

    /** Stops processing, then deletes documents, extracted text, vectors, chats and study material. */
    suspend fun deleteAllData(): Outcome<Unit> {
        scheduler.cancelAll()
        val ids = documents.observeDocumentsSnapshot()
        conversations.deleteAll()
        ids.forEach { vectors.deleteDocument(it) }
        val result = documents.deleteAll()
        settings.setRemoteAiConsent(false)
        return result
    }

    private suspend fun DocumentRepository.observeDocumentsSnapshot(): List<String> =
        observeDocuments().first().map { it.id }
}
