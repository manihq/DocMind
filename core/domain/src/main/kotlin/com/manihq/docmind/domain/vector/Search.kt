package com.manihq.docmind.domain.vector

import com.manihq.docmind.domain.model.Document
import com.manihq.docmind.domain.model.DocumentChunk
import com.manihq.docmind.domain.repository.DocumentRepository
import com.manihq.docmind.domain.util.DocError
import com.manihq.docmind.domain.util.Outcome

enum class SearchMode { KEYWORD, SEMANTIC }

data class SearchHit(
    val document: Document,
    val chunk: DocumentChunk,
    /** Cosine similarity for semantic hits; 1.0 for keyword hits. Ranking signal only — not a measure of truth. */
    val score: Float,
    val snippet: String,
    val mode: SearchMode,
)

data class SearchResults(val hits: List<SearchHit>, val modelLabel: String?)

/** Keyword search over stored chunk text, implemented by the data layer (SQL LIKE). */
fun interface KeywordIndex {
    suspend fun search(query: String, documentId: String?, limit: Int): List<DocumentChunk>
}

/**
 * Semantic and keyword search across all documents or one document. Semantic search embeds the query with the
 * best model that has vectors for the target documents (remote if indexed, otherwise on-device).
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
        return Outcome.Success(SearchResults(toHits(matches, SearchMode.SEMANTIC) { chunk -> snippet(chunk.text, null) }, service.label))
    }

    suspend fun keyword(query: String, documentId: String? = null, limit: Int = 50): Outcome<SearchResults> {
        val q = query.trim()
        if (q.length < 2) return Outcome.Failure(DocError.Validation("Type at least 2 characters."))
        val chunks = keywordIndex.search(q, documentId, limit)
        val matches = chunks.map { VectorMatch(it.id, it.documentId, 1f) }
        return Outcome.Success(SearchResults(toHits(matches, SearchMode.KEYWORD) { chunk -> snippet(chunk.text, q) }, null))
    }

    /**
     * Embeds [query] and runs a vector search, preferring the remote model when the documents are indexed with it.
     * Shared with the RAG retriever.
     */
    suspend fun vectorSearch(query: String, documentIds: Set<String>, topK: Int, minScore: Float): Outcome<Pair<EmbeddingService, List<VectorMatch>>> {
        val remote = providers.remote()
        val candidates = listOfNotNull(remote, providers.local)
        for (provider in candidates) {
            val service = EmbeddingService(provider)
            if (provider.isRemote && !hasVectors(documentIds, provider.modelId)) continue
            val vector = when (val e = service.embedQuery(query)) {
                is Outcome.Failure -> if (provider.isRemote) continue else return e
                is Outcome.Success -> e.value
            }
            return Outcome.Success(service to store.search(VectorQuery(vector, provider.modelId, topK, minScore, documentIds)))
        }
        return Outcome.Failure(DocError.NotConfigured("No embedding model is available."))
    }

    private suspend fun hasVectors(documentIds: Set<String>, modelId: String): Boolean =
        if (documentIds.isEmpty()) true else documentIds.any { store.count(it, modelId) > 0 }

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
