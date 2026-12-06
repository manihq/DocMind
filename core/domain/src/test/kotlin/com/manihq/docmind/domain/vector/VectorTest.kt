package com.manihq.docmind.domain.vector

import com.manihq.docmind.domain.fakes.FakeRemoteEmbeddings
import com.manihq.docmind.domain.util.DocError
import com.manihq.docmind.domain.util.Outcome
import kotlinx.coroutines.test.runTest
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

class VectorMathTest {
    @Test
    fun normalizeProducesUnitVectors() {
        val v = VectorMath.normalize(floatArrayOf(3f, 4f))
        assertEquals(0.6f, v[0], 1e-6f)
        assertEquals(1f, VectorMath.norm(v), 1e-6f)
    }

    @Test
    fun invalidVectorsAreRejected() {
        assertFailsWith<IllegalArgumentException> { VectorMath.normalize(floatArrayOf()) }
        assertFailsWith<IllegalArgumentException> { VectorMath.normalize(floatArrayOf(0f, 0f)) }
        assertFailsWith<IllegalArgumentException> { VectorMath.normalize(floatArrayOf(1f, Float.NaN)) }
        assertFailsWith<IllegalArgumentException> { VectorMath.dot(floatArrayOf(1f), floatArrayOf(1f, 2f)) }
    }

    @Test
    fun cosineSimilarity() {
        assertEquals(1f, VectorMath.cosine(floatArrayOf(1f, 1f), floatArrayOf(2f, 2f)), 1e-6f)
        assertEquals(0f, VectorMath.cosine(floatArrayOf(1f, 0f), floatArrayOf(0f, 5f)), 1e-6f)
        assertEquals(-1f, VectorMath.cosine(floatArrayOf(1f, 0f), floatArrayOf(-3f, 0f)), 1e-6f)
    }

    @Test
    fun topKKeepsTheBestInOrder() {
        val matches = (1..100).map { VectorMatch("c$it", "d", it / 100f) }.shuffled()
        assertEquals(listOf("c100", "c99", "c98"), topK(matches.asSequence(), 3).map { it.chunkId })
        assertTrue(topK(matches.asSequence(), 0).isEmpty())
    }
}

class InMemoryVectorStoreTest {
    private val store = InMemoryVectorStore()

    @Test
    fun searchRanksByCosineAndFiltersByDocumentModelAndThreshold() = runTest {
        store.upsert(listOf(
            VectorRecord("a1", "A", floatArrayOf(1f, 0f, 0f), "m"),
            VectorRecord("a2", "A", floatArrayOf(0.7f, 0.7f, 0f), "m"),
            VectorRecord("b1", "B", floatArrayOf(0.9f, 0.1f, 0f), "m"),
            VectorRecord("x1", "A", floatArrayOf(1f, 0f, 0f), "other-model"),
        ))
        val all = store.search(VectorQuery(floatArrayOf(1f, 0f, 0f), "m", topK = 10))
        assertEquals(listOf("a1", "b1", "a2"), all.map { it.chunkId })
        assertEquals(listOf("a1", "a2"), store.search(VectorQuery(floatArrayOf(1f, 0f, 0f), "m", documentIds = setOf("A"))).map { it.chunkId })
        assertEquals(listOf("a1", "b1"), store.search(VectorQuery(floatArrayOf(1f, 0f, 0f), "m", minScore = 0.9f)).map { it.chunkId })
        assertEquals(1, store.search(VectorQuery(floatArrayOf(1f, 0f, 0f), "m", topK = 1)).size)
    }

    @Test
    fun emptyStoreAndDeletedDocumentsReturnNothing() = runTest {
        assertTrue(store.search(VectorQuery(floatArrayOf(1f), "m")).isEmpty())
        store.upsert(listOf(VectorRecord("a1", "A", floatArrayOf(1f), "m")))
        store.deleteDocument("A")
        assertTrue(store.search(VectorQuery(floatArrayOf(1f), "m")).isEmpty())
    }
}

class EmbeddingTest {
    private val hashing = HashingEmbeddingProvider()

    @Test
    fun hashingEmbeddingsAreDeterministicNormalisedAndLexicallyMeaningful() {
        val a = hashing.vectorize("Photosynthesis converts sunlight into chemical energy in plants.")
        val b = hashing.vectorize("Photosynthesis converts sunlight into chemical energy in plants.")
        assertTrue(a.contentEquals(b))
        assertEquals(1f, VectorMath.norm(a), 1e-5f)

        val query = hashing.vectorize("how do plants convert sunlight")
        val related = hashing.vectorize("Plants convert sunlight using photosynthesis.")
        val unrelated = hashing.vectorize("The quarterly revenue grew by twelve percent.")
        assertTrue(VectorMath.dot(query, related) > VectorMath.dot(query, unrelated) + 0.2f)
    }

    @Test
    fun stopWordOnlyTextStillGivesAValidVector() {
        assertEquals(1f, VectorMath.norm(hashing.vectorize("the and of")), 1e-5f)
        assertEquals(listOf("embedding", "model"), HashingEmbeddingProvider.tokenize("The Embeddings of models"))
    }

    @Test
    fun serviceBatchesAndNormalises() = runTest {
        val remote = FakeRemoteEmbeddings(maxBatchSize = 3)
        val progress = mutableListOf<Int>()
        val vectors = EmbeddingService(remote).embed((1..7).map { "text $it" }, EmbeddingTask.DOCUMENT) { done, _ -> progress += done }.getOrNull()!!
        assertEquals(listOf(3, 3, 1), remote.batches)
        assertEquals(listOf(3, 6, 7), progress)
        assertTrue(vectors.all { abs(VectorMath.norm(it) - 1f) < 1e-5f })
    }

    @Test
    fun providerErrorsAndInvalidVectorsAreReported() = runTest {
        assertIs<DocError.Network>(EmbeddingService(FakeRemoteEmbeddings(fail = true)).embed(listOf("x"), EmbeddingTask.QUERY).errorOrNull())

        val broken = object : EmbeddingProvider {
            override val modelId = "broken"; override val label = "b"; override val maxBatchSize = 10; override val isRemote = true
            override suspend fun embed(texts: List<String>, task: EmbeddingTask): Outcome<List<FloatArray>> = Outcome.Success(texts.map { floatArrayOf(0f, 0f) })
        }
        assertEquals("The embedding service returned an invalid vector.", EmbeddingService(broken).embed(listOf("x"), EmbeddingTask.DOCUMENT).errorOrNull()?.message)

        val wrongCount = object : EmbeddingProvider {
            override val modelId = "w"; override val label = "w"; override val maxBatchSize = 10; override val isRemote = true
            override suspend fun embed(texts: List<String>, task: EmbeddingTask): Outcome<List<FloatArray>> = Outcome.Success(listOf(floatArrayOf(1f)))
        }
        assertIs<DocError.Ai>(EmbeddingService(wrongCount).embed(listOf("x", "y"), EmbeddingTask.DOCUMENT).errorOrNull())
    }
}
