package com.manihq.docmind.domain.rag

import com.manihq.docmind.domain.ai.EvidenceBlock
import com.manihq.docmind.domain.model.EvidenceLevel
import com.manihq.docmind.domain.util.DocError
import com.manihq.docmind.domain.util.Outcome
import com.manihq.docmind.domain.vector.HashingEmbeddingProvider
import com.manihq.docmind.domain.vector.SearchDocumentsUseCase
import com.manihq.docmind.domain.repository.DocumentRepository

object QueryValidator {
    const val MIN_LENGTH = 3
    const val MAX_LENGTH = 2000

    fun validate(question: String): Outcome<String> {
        val q = question.trim().replace(Regex("\\s+"), " ")
        return when {
            q.length < MIN_LENGTH -> Outcome.Failure(DocError.Validation("Ask a longer question."))
            q.length > MAX_LENGTH -> Outcome.Failure(DocError.Validation("Questions can be up to $MAX_LENGTH characters."))
            else -> Outcome.Success(q)
        }
    }
}

/**
 * Similarity thresholds differ by embedding model: lexical hashing vectors produce lower cosine scores than neural
 * embeddings. A score only ranks passages; it does not prove an answer is correct.
 */
data class RetrievalThresholds(val minScore: Float, val strongScore: Float) {
    companion object {
        val LEXICAL = RetrievalThresholds(minScore = 0.10f, strongScore = 0.22f)
        val NEURAL = RetrievalThresholds(minScore = 0.45f, strongScore = 0.62f)
        fun forModel(modelId: String) = if (modelId.startsWith("docmind-hashing")) LEXICAL else NEURAL
    }
}

data class RetrievedChunk(
    val chunkId: String,
    val documentId: String,
    val documentName: String,
    val pageNumber: Int,
    val chunkIndex: Int,
    val text: String,
    /** Cosine similarity from vector search. */
    val vectorScore: Float,
    /** Score after reranking; used for ordering. */
    val score: Float,
)

data class Retrieval(val chunks: List<RetrievedChunk>, val thresholds: RetrievalThresholds, val modelLabel: String)

/**
 * Query embedding → vector search (top-K, threshold, document filter) → duplicate removal → optional reranking.
 */
class Retriever(
    private val search: SearchDocumentsUseCase,
    private val repository: DocumentRepository,
    private val reranker: Reranker? = HybridReranker(),
    private val topK: Int = 6,
    private val candidatePool: Int = 20,
) {
    suspend fun retrieve(query: String, documentIds: Set<String>): Outcome<Retrieval> {
        val (service, matches) = when (val r = search.vectorSearch(query, documentIds, candidatePool, minScore = 0f)) {
            is Outcome.Failure -> return r
            is Outcome.Success -> r.value
        }
        val thresholds = RetrievalThresholds.forModel(service.modelId)
        val chunks = repository.getChunksByIds(matches.map { it.chunkId }).associateBy { it.id }
        val names = matches.map { it.documentId }.distinct().associateWith { repository.getDocument(it)?.name ?: "Document" }
        val candidates = matches.mapNotNull { m ->
            val c = chunks[m.chunkId] ?: return@mapNotNull null
            RetrievedChunk(c.id, c.documentId, names.getValue(c.documentId), c.pageNumber, c.chunkIndex, c.text, m.score, m.score)
        }.filter { it.vectorScore >= thresholds.minScore }
        val reranked = reranker?.rerank(query, candidates) ?: candidates
        return Outcome.Success(Retrieval(Deduplicator.dedupe(reranked).take(topK), thresholds, service.label))
    }
}

fun interface Reranker {
    fun rerank(query: String, chunks: List<RetrievedChunk>): List<RetrievedChunk>
}

/** Blends vector similarity with query-term coverage, which helps exact names, numbers and dates surface. */
class HybridReranker(private val vectorWeight: Float = 0.8f) : Reranker {
    override fun rerank(query: String, chunks: List<RetrievedChunk>): List<RetrievedChunk> {
        val terms = HashingEmbeddingProvider.tokenize(query).toSet()
        if (terms.isEmpty()) return chunks.sortedByDescending { it.score }
        return chunks.map { chunk ->
            val words = HashingEmbeddingProvider.tokenize(chunk.text).toSet()
            val coverage = terms.count { it in words }.toFloat() / terms.size
            chunk.copy(score = vectorWeight * chunk.vectorScore + (1 - vectorWeight) * coverage)
        }.sortedByDescending { it.score }
    }
}

/** Overlapping chunks often repeat the same sentences; keep the better one when two are near-duplicates. */
object Deduplicator {
    fun dedupe(chunks: List<RetrievedChunk>, maxOverlap: Float = 0.6f): List<RetrievedChunk> {
        val kept = mutableListOf<Pair<RetrievedChunk, Set<String>>>()
        for (chunk in chunks) {
            val tokens = HashingEmbeddingProvider.tokenize(chunk.text).toSet()
            val duplicate = kept.any { (other, otherTokens) ->
                other.documentId == chunk.documentId && jaccard(tokens, otherTokens) > maxOverlap
            }
            if (!duplicate) kept += chunk to tokens
        }
        return kept.map { it.first }
    }

    fun jaccard(a: Set<String>, b: Set<String>): Float {
        if (a.isEmpty() && b.isEmpty()) return 1f
        val intersection = a.count { it in b }
        return intersection.toFloat() / (a.size + b.size - intersection)
    }
}

/** Decides whether there is enough evidence to ask the model at all. */
object EvidencePolicy {
    fun assess(retrieval: Retrieval): EvidenceLevel {
        val top = retrieval.chunks.maxOfOrNull { it.vectorScore } ?: return EvidenceLevel.INSUFFICIENT
        return when {
            top >= retrieval.thresholds.strongScore -> EvidenceLevel.STRONG
            top >= retrieval.thresholds.minScore -> EvidenceLevel.PARTIAL
            else -> EvidenceLevel.INSUFFICIENT
        }
    }
}

data class BuiltContext(val blocks: List<EvidenceBlock>, val text: String, val estimatedTokens: Int)

/**
 * Builds the numbered evidence section under a token budget (≈4 characters per token). Whole blocks are kept in
 * relevance order; the first block that doesn't fit is truncated at a word boundary and the rest are dropped.
 */
class ContextBuilder(private val tokenBudget: Int = 3000) {
    fun build(chunks: List<RetrievedChunk>): BuiltContext {
        val budgetChars = tokenBudget * 4
        val blocks = mutableListOf<EvidenceBlock>()
        val text = StringBuilder()
        for (chunk in chunks) {
            val marker = blocks.size + 1
            val header = "[$marker] Source: ${chunk.documentName} — page ${chunk.pageNumber} (relevance ${String.format(java.util.Locale.US, "%.2f", chunk.vectorScore)})\n"
            val remaining = budgetChars - text.length - header.length - 2
            if (remaining < MIN_BLOCK_CHARS) break
            val body = if (chunk.text.length <= remaining) chunk.text else chunk.text.take(remaining).substringBeforeLast(' ') + " …"
            text.append(header).append(body).append("\n\n")
            blocks += EvidenceBlock(marker, chunk.documentId, chunk.documentName, chunk.pageNumber, chunk.chunkId, body, chunk.vectorScore)
            if (body.length < chunk.text.length) break
        }
        return BuiltContext(blocks, text.toString().trimEnd(), text.length / 4)
    }

    companion object {
        const val MIN_BLOCK_CHARS = 200
    }
}

