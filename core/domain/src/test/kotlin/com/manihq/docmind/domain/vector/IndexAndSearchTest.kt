package com.manihq.docmind.domain.vector

import com.manihq.docmind.domain.fakes.FakeDocumentRepository
import com.manihq.docmind.domain.fakes.FakeProviders
import com.manihq.docmind.domain.fakes.FakeRemoteEmbeddings
import com.manihq.docmind.domain.fakes.testDocument
import com.manihq.docmind.domain.model.DocumentChunk
import com.manihq.docmind.domain.util.DocError
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class IndexAndSearchTest {
    private val repo = FakeDocumentRepository()
    private val store = InMemoryVectorStore()
    private val providers = FakeProviders()

    private suspend fun givenDocument(id: String, vararg texts: String) {
        repo.put(testDocument(id, name = "Doc $id"))
        repo.saveChunks(id, texts.mapIndexed { i, t -> DocumentChunk("$id-c$i", id, i + 1, i, t, 0, t.length) })
        DocumentIndexer(repo, store, providers).run(id) {}
    }

    private val search get() = SearchDocumentsUseCase(repo, store, providers) { q, doc, limit ->
        repo.chunks.values.flatten().filter { it.text.contains(q, ignoreCase = true) && (doc == null || it.documentId == doc) }.take(limit)
    }

    @Test
    fun semanticSearchFindsTheRelevantChunkAcrossDocuments() = runTest {
        givenDocument("bio", "Photosynthesis converts sunlight into chemical energy stored in glucose.", "Cells divide by mitosis.")
        givenDocument("fin", "Quarterly revenue increased because of strong subscription sales.")

        val hits = search.semantic("how does photosynthesis store energy").getOrNull()!!.hits
        assertEquals("bio-c0", hits.first().chunk.id)
        assertEquals(1, hits.first().chunk.pageNumber)
        assertEquals("Doc bio", hits.first().document.name)

        val withinFinance = search.semantic("revenue growth", documentId = "fin").getOrNull()!!.hits
        assertTrue(withinFinance.all { it.document.id == "fin" })
    }

    @Test
    fun keywordSearchAndSnippets() = runTest {
        givenDocument("a", "The mitochondria is the powerhouse of the cell.")
        val hits = search.keyword("powerhouse").getOrNull()!!.hits
        assertEquals(SearchMode.KEYWORD, hits.single().mode)
        val long = "x ".repeat(200) + "needle" + " y".repeat(200)
        val snippet = SearchDocumentsUseCase.snippet(long, "needle")
        assertTrue(snippet.contains("needle") && snippet.startsWith("…") && snippet.endsWith("…"))
        assertIs<DocError.Validation>(search.semantic(" a ").errorOrNull())
    }

    @Test
    fun noMatchesGivesAnEmptyResult() = runTest {
        givenDocument("a", "Completely unrelated cooking recipe with tomatoes and basil.")
        assertTrue(search.semantic("quantum chromodynamics lattice", topK = 5, minScore = 0.3f).getOrNull()!!.hits.isEmpty())
    }

    @Test
    fun remoteIndexIsAddedWhenAvailableAndPreferredForSearch() = runTest {
        val remote = FakeRemoteEmbeddings()
        providers.remoteProvider = remote
        givenDocument("a", "Neural networks learn representations.", "Gradient descent minimises loss.")
        assertEquals(2, store.count("a", remote.modelId))
        assertEquals(2, store.count("a", providers.local.modelId))
        assertEquals("Fake remote", search.semantic("gradient descent").getOrNull()!!.modelLabel)
    }

    @Test
    fun remoteFailureFallsBackToTheLocalIndex() = runTest {
        val remote = FakeRemoteEmbeddings(fail = true)
        providers.remoteProvider = remote
        var reported: String? = null
        repo.put(testDocument("a"))
        repo.saveChunks("a", listOf(DocumentChunk("a-c0", "a", 1, 0, "Offline search still works with local vectors.", 0, 10)))
        DocumentIndexer(repo, store, providers) { reported = it }.run("a") {}

        assertEquals(DocError.Network().message, reported)
        assertEquals(1, store.count("a", providers.local.modelId))
        val results = search.semantic("offline search").getOrNull()!!
        assertEquals("On-device lexical embeddings", results.modelLabel)
        assertEquals("a-c0", results.hits.single().chunk.id)
    }

    @Test
    fun libraryWideSearchIncludesDocumentsIndexedOnlyOnDevice() = runTest {
        // Issue #3: "bio" is indexed while remote AI is off, "fin" after it is turned on.
        givenDocument("bio", "Photosynthesis converts sunlight into chemical energy stored in glucose.")
        providers.remoteProvider = FakeRemoteEmbeddings()
        givenDocument("fin", "Quarterly revenue increased because of strong subscription sales.")
        val status = RemoteIndexStatus(repo, store, providers)

        val mixed = search.semantic("photosynthesis sunlight energy").getOrNull()!!
        assertEquals("bio", mixed.hits.first().document.id)
        assertEquals("On-device lexical embeddings", mixed.modelLabel)
        assertNotNull(mixed.notice)
        assertEquals(listOf("bio"), status.documentsNeedingReindex())

        // One document that does have remote vectors still uses the remote model.
        assertEquals("Fake remote", search.semantic("revenue growth", documentId = "fin").getOrNull()!!.modelLabel)

        // After re-indexing, everything is covered and library-wide search uses the remote model again.
        DocumentIndexer(repo, store, providers).run("bio") {}
        val covered = search.semantic("photosynthesis sunlight energy").getOrNull()!!
        assertEquals("Fake remote", covered.modelLabel)
        assertNull(covered.notice)
        assertEquals("bio", covered.hits.first().document.id)
        assertTrue(status.documentsNeedingReindex().isEmpty())
    }

    @Test
    fun aRemoteModelChangeMarksDocumentsForReindexInsteadOfMixingVectors() = runTest {
        val remote = SwitchableRemote("model-a")
        providers.remoteProvider = remote
        givenDocument("a", "Neural networks learn representations.")
        assertEquals(1, store.count("a", "model-a"))

        remote.model = "model-b" // e.g. EMBEDDING_MODEL changed on the backend
        val results = search.semantic("neural networks").getOrNull()!!
        assertEquals("On-device lexical embeddings", results.modelLabel)
        assertEquals(listOf("a"), RemoteIndexStatus(repo, store, providers).documentsNeedingReindex())
    }

    private class SwitchableRemote(var model: String) : EmbeddingProvider {
        private val delegate = HashingEmbeddingProvider(64)
        override val modelId get() = model
        override val label = "Switchable remote"
        override val maxBatchSize = 10
        override val isRemote = true
        override suspend fun embed(texts: List<String>, task: EmbeddingTask) = delegate.embed(texts, task)
    }
}
