package com.manihq.docmind.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manihq.docmind.data.ai.BackendEmbeddingProvider
import com.manihq.docmind.data.ai.BackendModelCache
import com.manihq.docmind.data.ai.GeminiEmbeddingProvider
import com.manihq.docmind.data.network.createHttpClient
import com.manihq.docmind.data.repository.RoomDocumentRepository
import com.manihq.docmind.data.storage.FileStorage
import com.manihq.docmind.data.vector.RoomVectorStore
import com.manihq.docmind.data.vector.VectorCodec
import com.manihq.docmind.domain.model.DocumentChunk
import com.manihq.docmind.domain.util.DocError
import com.manihq.docmind.domain.vector.EmbeddingTask
import com.manihq.docmind.domain.vector.VectorQuery
import com.manihq.docmind.domain.vector.VectorRecord
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

@RunWith(AndroidJUnit4::class)
class VectorAndProvidersTest {
    private val db = inMemoryDb()
    private val repo = RoomDocumentRepository(db, FileStorage(context()), FakeClock())
    private val store = RoomVectorStore(db.embeddingDao())

    @After fun close() = db.close()

    @Test
    fun codecRoundTrips() {
        val v = floatArrayOf(0.25f, -1.5f, 3e-8f)
        assertContentEquals(v, VectorCodec.decode(VectorCodec.encode(v)))
    }

    @Test
    fun roomVectorStoreSearchesFiltersAndCascades() = runTest {
        listOf("A", "B").forEach { doc ->
            repo.insert(document(doc))
            repo.saveChunks(doc, listOf(DocumentChunk("$doc-0", doc, 1, 0, "x", 0, 1), DocumentChunk("$doc-1", doc, 2, 1, "y", 0, 1)))
        }
        store.upsert(listOf(
            VectorRecord("A-0", "A", floatArrayOf(1f, 0f), "m"), VectorRecord("A-1", "A", floatArrayOf(0f, 1f), "m"),
            VectorRecord("B-0", "B", floatArrayOf(0.8f, 0.2f), "m"), VectorRecord("B-1", "B", floatArrayOf(1f, 0f), "m2"),
        ))
        assertEquals(listOf("A-0", "B-0", "A-1"), store.search(VectorQuery(floatArrayOf(1f, 0f), "m", topK = 5)).map { it.chunkId })
        assertEquals(listOf("B-0"), store.search(VectorQuery(floatArrayOf(1f, 0f), "m", documentIds = setOf("B"))).map { it.chunkId })
        assertEquals(1, store.count("B", "m2"))

        // Re-chunking a document removes its vectors through the foreign key cascade.
        repo.saveChunks("A", listOf(DocumentChunk("A-new", "A", 1, 0, "z", 0, 1)))
        store.deleteDocument("A")
        assertEquals(listOf("B-0"), store.search(VectorQuery(floatArrayOf(1f, 0f), "m", topK = 5)).map { it.chunkId })
    }

    @Test
    fun backendEmbeddingProviderUsesTheDocumentedContract() = runTest {
        var body = ""
        val client = createHttpClient(MockEngine { request ->
            assertEquals("https://ai.example.com/v1/embeddings", request.url.toString())
            body = String(request.body.toByteArray())
            respond("""{"model":"text-embedding","vectors":[[0.1,0.2],[0.3,0.4]]}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        })
        val provider = BackendEmbeddingProvider(client, "https://ai.example.com/")
        val vectors = provider.embed(listOf("a", "b"), EmbeddingTask.QUERY).getOrNull()!!
        assertEquals(2, vectors.size)
        // Issue #1: the documented, upper-case task values.
        assertTrue(body.contains("\"task\":\"QUERY\""), body)
        // Issue #2: vectors are stored under the model the backend reports.
        assertEquals("backend:text-embedding", provider.modelId)
    }

    @Test
    fun backendModelIdComesFromTheServerAndIsCachedPerBackend() = runTest {
        var modelCalls = 0
        val client = createHttpClient(MockEngine { request ->
            assertEquals("https://ai.example.com/v1/embeddings/model", request.url.toString())
            modelCalls++
            respond("""{"model":"gemini-embedding-001-768"}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        })
        val cache = BackendModelCache()
        assertEquals(BackendEmbeddingProvider.UNKNOWN_MODEL_ID, BackendEmbeddingProvider(client, "https://ai.example.com", cache).modelId)
        assertEquals("backend:gemini-embedding-001-768", BackendEmbeddingProvider(client, "https://ai.example.com", cache).currentModelId())
        // A new provider instance for the same backend reuses the cached model.
        val again = BackendEmbeddingProvider(client, "https://ai.example.com", cache)
        assertEquals("backend:gemini-embedding-001-768", again.currentModelId())
        assertEquals("backend:gemini-embedding-001-768", again.modelId)
        assertEquals(1, modelCalls)

        val offline = createHttpClient(MockEngine { respondError(HttpStatusCode.ServiceUnavailable) })
        assertEquals(null, BackendEmbeddingProvider(offline, "https://ai.example.com").currentModelId())
    }

    @Test
    fun geminiProviderParsesEmbeddingsAndMapsErrors() = runTest {
        val ok = createHttpClient(MockEngine { request ->
            assertEquals("test-key", request.headers["x-goog-api-key"])
            assertTrue(request.url.encodedPath.endsWith("/models/gemini-embedding-001:batchEmbedContents"))
            respond("""{"embeddings":[{"values":[1.0,0.0]}]}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        })
        assertEquals(1, GeminiEmbeddingProvider(ok, "test-key", "gemini-embedding-001").embed(listOf("a"), EmbeddingTask.DOCUMENT).getOrNull()!!.size)

        val limited = createHttpClient(MockEngine { respondError(HttpStatusCode.TooManyRequests) })
        val error = GeminiEmbeddingProvider(limited, "k", "m").embed(listOf("a"), EmbeddingTask.DOCUMENT).errorOrNull()
        assertIs<DocError.Ai>(error)
        assertTrue(error.message.contains("rate limited"))
    }
}
