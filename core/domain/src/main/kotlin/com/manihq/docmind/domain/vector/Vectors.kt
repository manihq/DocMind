package com.manihq.docmind.domain.vector

import kotlin.math.sqrt

object VectorMath {
    fun norm(v: FloatArray): Float {
        var sum = 0.0
        for (x in v) sum += x.toDouble() * x
        return sqrt(sum).toFloat()
    }

    /** L2-normalises [v]. Rejects empty, non-finite and all-zero vectors (they can't be compared meaningfully). */
    fun normalize(v: FloatArray): FloatArray {
        require(v.isNotEmpty()) { "Empty vector" }
        require(v.all { it.isFinite() }) { "Vector contains NaN or infinity" }
        val n = norm(v)
        require(n > 1e-12f) { "Zero vector" }
        return FloatArray(v.size) { v[it] / n }
    }

    fun dot(a: FloatArray, b: FloatArray): Float {
        require(a.size == b.size) { "Dimension mismatch: ${a.size} vs ${b.size}" }
        var sum = 0f
        for (i in a.indices) sum += a[i] * b[i]
        return sum
    }

    /** Cosine similarity in [-1, 1]. For already-normalised vectors this equals the dot product. */
    fun cosine(a: FloatArray, b: FloatArray): Float {
        val denominator = norm(a) * norm(b)
        return if (denominator == 0f) 0f else (dot(a, b) / denominator).coerceIn(-1f, 1f)
    }
}

data class VectorRecord(val chunkId: String, val documentId: String, val vector: FloatArray, val modelId: String) {
    override fun equals(other: Any?) = other is VectorRecord && other.chunkId == chunkId && other.modelId == modelId
    override fun hashCode() = 31 * chunkId.hashCode() + modelId.hashCode()
}

data class VectorMatch(val chunkId: String, val documentId: String, val score: Float)

data class VectorQuery(
    val vector: FloatArray,
    val modelId: String,
    val topK: Int = 8,
    /** Matches below this cosine similarity are dropped. */
    val minScore: Float = 0f,
    /** Empty means "all documents". */
    val documentIds: Set<String> = emptySet(),
)

/**
 * Replaceable vector index. The initial implementation is an exact (brute-force) cosine search over vectors stored
 * in Room, which is fast enough for thousands of chunks on a phone; a dedicated vector database or ANN index can be
 * swapped in behind this interface later.
 */
interface VectorStore {
    suspend fun upsert(records: List<VectorRecord>)
    suspend fun deleteDocument(documentId: String)
    suspend fun search(query: VectorQuery): List<VectorMatch>
    suspend fun count(documentId: String, modelId: String): Int
}

/** Keeps the best [k] matches without sorting every candidate (O(n log k)). */
fun topK(candidates: Sequence<VectorMatch>, k: Int): List<VectorMatch> {
    if (k <= 0) return emptyList()
    val heap = java.util.PriorityQueue<VectorMatch>(k + 1, compareBy { it.score })
    for (c in candidates) {
        heap.add(c)
        if (heap.size > k) heap.poll()
    }
    return heap.sortedByDescending { it.score }
}

/** Exact in-memory store; used in tests and as the reference implementation of [VectorStore]. */
class InMemoryVectorStore : VectorStore {
    private val records = linkedMapOf<Pair<String, String>, VectorRecord>()

    override suspend fun upsert(records: List<VectorRecord>) {
        records.forEach { this.records[it.chunkId to it.modelId] = it.copy(vector = VectorMath.normalize(it.vector)) }
    }

    override suspend fun deleteDocument(documentId: String) {
        records.entries.removeAll { it.value.documentId == documentId }
    }

    override suspend fun search(query: VectorQuery): List<VectorMatch> {
        val q = VectorMath.normalize(query.vector)
        val candidates = records.values.asSequence()
            .filter { it.modelId == query.modelId && (query.documentIds.isEmpty() || it.documentId in query.documentIds) }
            .map { VectorMatch(it.chunkId, it.documentId, VectorMath.dot(q, it.vector)) }
            .filter { it.score >= query.minScore }
        return topK(candidates, query.topK)
    }

    override suspend fun count(documentId: String, modelId: String) = records.values.count { it.documentId == documentId && it.modelId == modelId }
}
