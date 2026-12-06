package com.manihq.docmind.domain.ingestion

import com.manihq.docmind.domain.model.DocumentPage
import com.manihq.docmind.domain.model.DocumentStatus
import com.manihq.docmind.domain.repository.DocumentRepository
import com.manihq.docmind.domain.util.DocError
import com.manihq.docmind.domain.util.DocException
import com.manihq.docmind.domain.util.Outcome
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException

/** One indexing step after chunking (embeddings are added by the vector layer). */
fun interface IndexingStep {
    suspend fun run(documentId: String, onProgress: suspend (Float) -> Unit)
}

/**
 * Document ingestion: extract → normalise → chunk → (index). Status and progress are written to the repository at
 * every stage so the UI can show them; failures and cancellation leave the document in FAILED with a user-safe reason.
 */
class IngestionPipeline(
    private val repository: DocumentRepository,
    private val extractor: TextExtractor,
    private val chunker: TextChunker,
    private val indexing: IndexingStep? = null,
) {
    suspend fun process(documentId: String): Outcome<Unit> {
        val document = repository.getDocument(documentId) ?: return Outcome.Failure(DocError.NotFound())
        return try {
            repository.updateStatus(documentId, DocumentStatus.EXTRACTING, 0f)
            var lastReported = -1f
            val extraction = extractor.extract(document) { done, total ->
                val progress = if (total == 0) 1f else done.toFloat() / total
                if (progress - lastReported >= 0.05f || done == total) {
                    lastReported = progress
                    repository.updateStatus(documentId, DocumentStatus.EXTRACTING, progress)
                }
            }
            val pages = extraction.pages
                .map { DocumentPage(documentId, it.pageNumber, TextNormalizer.normalize(it.text), it.usedOcr) }
                .filter { it.text.isNotBlank() }
            if (pages.isEmpty()) throw DocException(DocError.Extraction())
            repository.savePages(documentId, pages, extraction.pageCount)

            repository.updateStatus(documentId, DocumentStatus.CHUNKING, 0f)
            val chunks = chunker.chunk(documentId, pages)
            repository.saveChunks(documentId, chunks)
            repository.updateStatus(documentId, DocumentStatus.CHUNKING, 1f)

            indexing?.let { step ->
                repository.updateStatus(documentId, DocumentStatus.EMBEDDING, 0f)
                step.run(documentId) { repository.updateStatus(documentId, DocumentStatus.EMBEDDING, it) }
            }
            repository.updateStatus(documentId, DocumentStatus.READY, 1f)
            Outcome.Success(Unit)
        } catch (e: CancellationException) {
            withContext(NonCancellable) { repository.updateStatus(documentId, DocumentStatus.FAILED, 0f, "Processing was cancelled.") }
            throw e
        } catch (e: DocException) {
            repository.updateStatus(documentId, DocumentStatus.FAILED, 0f, e.error.message)
            Outcome.Failure(e.error)
        } catch (e: Exception) {
            val error = DocError.Extraction("Processing failed. Try again.", e)
            repository.updateStatus(documentId, DocumentStatus.FAILED, 0f, error.message)
            Outcome.Failure(error)
        }
    }
}

/** Schedules background processing. Implemented with WorkManager (unique work per document). */
interface ProcessingScheduler {
    fun enqueue(documentId: String)
    /** Cancels any running work and starts again from extraction. */
    fun retry(documentId: String)
    fun cancel(documentId: String)
    fun cancelAll()
}
