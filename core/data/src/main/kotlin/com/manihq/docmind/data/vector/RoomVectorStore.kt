package com.manihq.docmind.data.vector

import com.manihq.docmind.data.db.EmbeddingDao
import com.manihq.docmind.data.db.EmbeddingEntity
import com.manihq.docmind.domain.vector.VectorMatch
import com.manihq.docmind.domain.vector.VectorMath
import com.manihq.docmind.domain.vector.VectorQuery
import com.manihq.docmind.domain.vector.VectorRecord
import com.manihq.docmind.domain.vector.VectorStore
import com.manihq.docmind.domain.vector.topK
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Float32 little-endian encoding for vectors stored as BLOBs. */
object VectorCodec {
    fun encode(v: FloatArray): ByteArray = ByteBuffer.allocate(v.size * 4).order(ByteOrder.LITTLE_ENDIAN).apply { asFloatBuffer().put(v) }.array()

    fun decode(bytes: ByteArray): FloatArray {
        require(bytes.size % 4 == 0) { "Corrupt vector blob" }
        val out = FloatArray(bytes.size / 4)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(out)
        return out
    }
}

/**
 * Exact cosine search over vectors persisted in Room. Decoded vectors are cached per document and model so repeated
 * queries don't re-read and re-decode BLOBs; the cache is invalidated whenever a document's vectors change.
 * Vectors are stored normalised, so cosine similarity is a dot product.
 */
class RoomVectorStore(private val dao: EmbeddingDao) : VectorStore {
    private val cache = HashMap<Pair<String, String>, List<Pair<String, FloatArray>>>()
    private val lock = Mutex()

    override suspend fun upsert(records: List<VectorRecord>) {
        if (records.isEmpty()) return
        withContext(Dispatchers.IO) {
            records.chunked(500).forEach { batch ->
                dao.insertAll(batch.map {
                    val v = VectorMath.normalize(it.vector)
                    EmbeddingEntity("${it.chunkId}:${it.modelId}", it.chunkId, it.documentId, VectorCodec.encode(v), v.size, it.modelId)
                })
            }
        }
        lock.withLock { records.map { it.documentId }.toSet().forEach { doc -> cache.keys.removeAll { it.first == doc } } }
    }

    override suspend fun deleteDocument(documentId: String) {
        withContext(Dispatchers.IO) { dao.deleteForDocument(documentId) }
        lock.withLock { cache.keys.removeAll { it.first == documentId } }
    }

    override suspend fun count(documentId: String, modelId: String): Int = dao.countForDocument(documentId, modelId)

    override suspend fun search(query: VectorQuery): List<VectorMatch> = withContext(Dispatchers.Default) {
        val q = VectorMath.normalize(query.vector)
        val rows = lock.withLock { loadVectors(query) }
        val candidates = rows.asSequence().flatMap { (documentId, vectors) ->
            vectors.asSequence().filter { it.second.size == q.size }.map { (chunkId, v) -> VectorMatch(chunkId, documentId, VectorMath.dot(q, v)) }
        }.filter { it.score >= query.minScore }
        topK(candidates, query.topK)
    }

    /** Returns (documentId -> vectors) for the query's documents and model, reading only uncached documents from Room. */
    private suspend fun loadVectors(query: VectorQuery): List<Pair<String, List<Pair<String, FloatArray>>>> = withContext(Dispatchers.IO) {
        val documentIds = dao.documentsWithVectors(query.modelId, query.documentIds.toList(), query.documentIds.isEmpty())
        val missing = documentIds.filter { (it to query.modelId) !in cache }
        missing.chunked(500).forEach { batch ->
            dao.getForDocuments(query.modelId, batch).groupBy { it.documentId }.forEach { (documentId, rows) ->
                cache[documentId to query.modelId] = rows.map { it.chunkId to VectorCodec.decode(it.vectorData) }
            }
        }
        documentIds.mapNotNull { id -> cache[id to query.modelId]?.let { id to it } }
    }
}
