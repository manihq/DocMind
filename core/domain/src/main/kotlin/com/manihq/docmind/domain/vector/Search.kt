package com.manihq.docmind.domain.vector

import com.manihq.docmind.domain.model.Document
import com.manihq.docmind.domain.model.DocumentChunk
import com.manihq.docmind.domain.repository.DocumentRepository
import com.manihq.docmind.domain.util.DocError
import com.manihq.docmind.domain.util.Outcome
import kotlinx.coroutines.flow.first

enum class SearchMode { KEYWORD, SEMANTIC }

data class SearchHit(
    val document: Document,
    val chunk: DocumentChunk,
    /** Cosine similarity for semantic hits; 1.0 for keyword hits. Ranking signal only — not a measure of truth. */
    val score: Float,
    val snippet: String,
    val mode: SearchMode,
)

data class SearchResults(
    val hits: List<SearchHit>,
    val modelLabel: String?,
    /** Shown with the results, e.g. when the on-device model was used although a remote one is on. */
    val notice: String? = null,
)

/** Keyword search over stored chunk text, implemented by the data layer (SQL LIKE). */
fun interface KeywordIndex {
    suspend fun search(query: String, documentId: String?, limit: Int): List<DocumentChunk>
}

/**
 * Semantic and keyword search across all documents or one document. Semantic search uses the remote model only
 * when every indexed document in scope has vectors from the remote model's current version; otherwise it uses the
 * on-device model, which every document has, so no document silently drops out of the results.
 */
class SearchDocumentsUseCase(
    private val repository: DocumentRepository,
    private val store: VectorStore,
    private val providers: EmbeddingProviders,
    private val keywordIndex: KeywordIndex,
) {
    suspend fun semantic(query: String, documentId: String? = null, topK: Int = 20, minScore: Float = 0.05f): Outcome<SearchResults> {
        val q = query.trim()
        if (q.length < 2) return Outcome.Failure(DocError.Validation("Type at least 2 characters."))
        val (service, matches) = when (val r = vectorSearch(q, documentId?.let { setOf(it) }.orEmpty(), topK, minScore)) {
            is Outcome.Failure -> return r
            is Outcome.Success -> r.value
        }
        val remote = providers.remote()
        val notice = if (remote != null && !service.isRemote) {
            "Searched with the on-device model: not every document is indexed with ${remote.label} yet, or it couldn't be reached. " +
                "You can re-index documents in Settings."
        } else {
            null
        }
        return Outcome.Success(SearchResults(toHits(matches, SearchMode.SEMANTIC) { chunk -> snippet(chunk.text, null) }, service.label, notice))
    }

    suspend fun keyword(query: String, documentId: String? = null, limit: Int = 50): Outcome<SearchResults> {
        val q = query.trim()
        if (q.length < 2) return Outcome.Failure(DocError.Validation("Type at least 2 characters."))
        val chunks = keywordIndex.search(q, documentId, limit)
        val matches = chunks.map { VectorMatch(it.id, it.documentId, 1f) }
        return Outcome.Success(SearchResults(toHits(matches, SearchMode.KEYWORD) { chunk -> snippet(chunk.text, q) }, null))
    }

    /**
     * Embeds [query] and runs a vector search over [documentIds] (empty = all documents). Uses the remote model only
     * if it covers every indexed document in scope; otherwise, or if the remote call fails, the on-device model.
     * Shared with the RAG retriever.
     */
    suspend fun vectorSearch(query: String, documentIds: Set<String>, topK: Int, minScore: Float): Outcome<Pair<EmbeddingService, List<VectorMatch>>> {
        val remote = providers.remote()
        if (remote != null) {
            val remoteModel = remote.currentModelId()
            if (remoteModel != null && coversScope(documentIds, remoteModel)) {
                val service = EmbeddingService(remote)
                val vector = service.embedQuery(query).getOrNull()
                // The model id after the call: the query vector is in that space.
                if (vector != null) return Outcome.Success(service to store.search(VectorQuery(vector, service.modelId, topK, minScore, documentIds)))
            }
        }
        val local = EmbeddingService(providers.local)
        return when (val e = local.embedQuery(query)) {
            is Outcome.Failure -> e
            is Outcome.Success -> Outcome.Success(local to store.search(VectorQuery(e.value, local.modelId, topK, minScore, documentIds)))
        }
    }

    /** True when every document in scope that has been indexed at all has vectors for [modelId]. */
    private suspend fun coversScope(documentIds: Set<String>, modelId: String): Boolean {
        val scope = documentIds.ifEmpty { repository.observeDocuments().first().map { it.id }.toSet() }
        val indexed = scope.filter { store.count(it, modelId) > 0 || store.count(it, providers.local.modelId) > 0 }
        return indexed.isNotEmpty() && indexed.all { store.count(it, modelId) > 0 }
    }

    private suspend fun toHits(matches: List<VectorMatch>, mode: SearchMode, snippetOf: (DocumentChunk) -> String): List<SearchHit> {
        val chunks = repository.getChunksByIds(matches.map { it.chunkId }).associateBy { it.id }
        val docs = matches.map { it.documentId }.distinct().mapNotNull { repository.getDocument(it) }.associateBy { it.id }
        return matches.mapNotNull { m ->
            val chunk = chunks[m.chunkId] ?: return@mapNotNull null
            val doc = docs[m.documentId] ?: return@mapNotNull null
            SearchHit(doc, chunk, m.score, snippetOf(chunk), mode)
        }
    }

    companion object {
        /** A ~220-character window around the first keyword occurrence (or the chunk start). */
        fun snippet(text: String, keyword: String?, width: Int = 220): String {
            val clean = text.replace('\n', ' ')
            val at = keyword?.let { clean.indexOf(it, ignoreCase = true) } ?: -1
            if (clean.length <= width) return clean
            val start = if (at < 0) 0 else (at - width / 3).coerceIn(0, clean.length - width)
            val end = (start + width).coerceAtMost(clean.length)
            return (if (start > 0) "…" else "") + clean.substring(start, end).trim() + (if (end < clean.length) "…" else "")
        }
    }
}
