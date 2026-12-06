package com.manihq.docmind.domain.vector

import com.manihq.docmind.domain.ingestion.IndexingStep
import com.manihq.docmind.domain.repository.DocumentRepository
import com.manihq.docmind.domain.util.DocException
import com.manihq.docmind.domain.util.Outcome

/**
 * Which embedding models are available right now. The on-device model is always available; a remote neural model is
 * returned only when the user has selected a remote AI provider and consented to sending text to it.
 */
interface EmbeddingProviders {
    val local: EmbeddingProvider
    suspend fun remote(): EmbeddingProvider?
}

/**
 * Embeds every chunk of a document and stores the vectors. The on-device index is always built (so search works
 * offline); a remote index is added when available. A remote failure doesn't fail ingestion — the document stays
 * searchable with the local index.
 */
class DocumentIndexer(
    private val repository: DocumentRepository,
    private val store: VectorStore,
    private val providers: EmbeddingProviders,
    private val onRemoteFailure: (String) -> Unit = {},
) : IndexingStep {

    override suspend fun run(documentId: String, onProgress: suspend (Float) -> Unit) {
        val chunks = repository.getChunks(documentId)
        store.deleteDocument(documentId)
        if (chunks.isEmpty()) return onProgress(1f)
        val remote = providers.remote()
        val services = listOfNotNull(EmbeddingService(providers.local), remote?.let { EmbeddingService(it) })
        services.forEachIndexed { serviceIndex, service ->
            val result = service.embed(chunks.map { it.text }, EmbeddingTask.DOCUMENT) { done, total ->
                onProgress((serviceIndex + done.toFloat() / total) / services.size)
            }
            when (result) {
                is Outcome.Success -> store.upsert(chunks.zip(result.value) { chunk, vector -> VectorRecord(chunk.id, documentId, vector, service.modelId) })
                is Outcome.Failure -> if (service.isRemote) onRemoteFailure(result.error.message) else throw DocException(result.error)
            }
        }
        onProgress(1f)
    }
}
