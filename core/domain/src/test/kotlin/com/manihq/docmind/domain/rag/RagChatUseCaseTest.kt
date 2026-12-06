package com.manihq.docmind.domain.rag

import app.cash.turbine.test
import com.manihq.docmind.domain.fakes.FakeConversationRepository
import com.manihq.docmind.domain.fakes.FakeDocumentRepository
import com.manihq.docmind.domain.fakes.FakeLlmProviders
import com.manihq.docmind.domain.fakes.FakeProviders
import com.manihq.docmind.domain.fakes.ScriptedLlm
import com.manihq.docmind.domain.fakes.testDocument
import com.manihq.docmind.domain.model.DocumentChunk
import com.manihq.docmind.domain.model.EvidenceLevel
import com.manihq.docmind.domain.model.MessageRole
import com.manihq.docmind.domain.util.DocError
import com.manihq.docmind.domain.util.Outcome
import com.manihq.docmind.domain.vector.DocumentIndexer
import com.manihq.docmind.domain.vector.InMemoryVectorStore
import com.manihq.docmind.domain.vector.SearchDocumentsUseCase
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RagChatUseCaseTest {
    private val docs = FakeDocumentRepository()
    private val store = InMemoryVectorStore()
    private val embeddings = FakeProviders()
    private val chats = FakeConversationRepository()
    private val llm = ScriptedLlm()
    private val providers = FakeLlmProviders(Outcome.Success(llm))
    private var id = 0
    private var time = 0L
    private val useCase = RagChatUseCase(
        Retriever(SearchDocumentsUseCase(docs, store, embeddings) { _, _, _ -> emptyList() }, docs),
        ContextBuilder(), providers, chats, { "id${id++}" }, { time++ },
    )

    private suspend fun givenDocument() {
        docs.put(testDocument("bio", name = "Biology"))
        val texts = listOf(
            "Photosynthesis converts sunlight into chemical energy stored in glucose inside chloroplasts.",
            "Mitosis is the process of cell division that produces two identical daughter cells.",
        )
        docs.saveChunks("bio", texts.mapIndexed { i, t -> DocumentChunk("bio-c$i", "bio", i + 4, i, t, 0, t.length) })
        DocumentIndexer(docs, store, embeddings).run("bio") {}
    }

    @Test
    fun groundedAnswerStreamsAndPersistsWithCitations() = runTest {
        givenDocument()
        llm.chunks = listOf("Plants convert ", "sunlight into energy [1]", " and also [7].")
        useCase.ask("c", "How does photosynthesis store energy?", setOf("bio")).test {
            assertEquals(ChatEvent.Retrieving, awaitItem())
            val generating = awaitItem()
            assertIs<ChatEvent.Generating>(generating)
            assertEquals("Scripted", generating.providerLabel)
            assertEquals("Plants convert ", (awaitItem() as ChatEvent.Partial).text)
            awaitItem(); awaitItem()
            val done = awaitItem()
            assertIs<ChatEvent.Completed>(done)
            assertEquals("Plants convert sunlight into energy [1] and also.", done.message.content)
            assertEquals(4, done.message.citations.single().pageNumber)
            assertEquals("Biology", done.message.citations.single().documentName)
            awaitComplete()
        }
        val saved = chats.getMessages("c")
        assertEquals(listOf(MessageRole.USER, MessageRole.ASSISTANT), saved.map { it.role })
        val prompt = llm.requests.single().messages.last().text
        assertTrue(prompt.contains("Photosynthesis converts sunlight") && prompt.contains("Question: How does photosynthesis store energy?"))
    }

    @Test
    fun insufficientEvidenceDoesNotCallTheModel() = runTest {
        givenDocument()
        val events = useCase.ask("c", "What is the GDP of Portugal in 1850?", setOf("bio")).toList()
        val done = events.last()
        assertIs<ChatEvent.Completed>(done)
        assertEquals(EvidenceLevel.INSUFFICIENT, done.message.evidence)
        assertTrue(done.message.content.contains("won't guess"))
        assertTrue(llm.requests.isEmpty())
    }

    @Test
    fun consentAndConfigurationErrorsAreSurfaced() = runTest {
        givenDocument()
        providers.result = Outcome.Failure(DocError.ConsentRequired())
        val done = useCase.ask("c", "photosynthesis energy glucose", setOf("bio")).toList().last()
        assertIs<ChatEvent.Failed>(done)
        assertIs<DocError.ConsentRequired>(done.error)
        assertNull(done.partial)
    }

    @Test
    fun networkFailureKeepsPartialAnswerWithError() = runTest {
        givenDocument()
        llm.chunks = listOf("Partial answer [1]")
        llm.failAfter = DocError.Network("offline")
        val done = useCase.ask("c", "photosynthesis energy glucose", setOf("bio")).toList().last()
        assertIs<ChatEvent.Failed>(done)
        assertEquals("offline", done.partial!!.errorMessage)
        assertEquals("offline", chats.getMessages("c").last().errorMessage)
    }

    @Test
    fun stoppingGenerationKeepsWhatWasProduced() = runTest {
        givenDocument()
        llm.chunks = listOf("Half an answer [1]")
        llm.hang = true
        val job = launch { useCase.ask("c", "photosynthesis energy glucose", setOf("bio")).collect {} }
        advanceUntilIdle()
        job.cancel()
        advanceUntilIdle()
        val last = chats.getMessages("c").last()
        assertEquals("Stopped", last.errorMessage)
        assertEquals("Half an answer [1]", last.content)
    }

    @Test
    fun regenerateReplacesThePreviousAnswer() = runTest {
        givenDocument()
        llm.chunks = listOf("First [1]")
        useCase.ask("c", "photosynthesis energy glucose", setOf("bio")).toList()
        llm.chunks = listOf("Second [1]")
        useCase.regenerate("c", setOf("bio")).toList()
        assertEquals(listOf("photosynthesis energy glucose", "Second [1]"), chats.getMessages("c").map { it.content })
    }

    @Test
    fun invalidQuestionFailsFast() = runTest {
        val done = useCase.ask("c", "?", emptySet()).toList().single()
        assertIs<DocError.Validation>((done as ChatEvent.Failed).error)
    }
}
