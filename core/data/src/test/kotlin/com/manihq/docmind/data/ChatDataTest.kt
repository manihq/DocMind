package com.manihq.docmind.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manihq.docmind.data.ai.BackendLlmClient
import com.manihq.docmind.data.ai.GeminiDevLlmClient
import com.manihq.docmind.data.network.createHttpClient
import com.manihq.docmind.data.repository.RoomConversationRepository
import com.manihq.docmind.data.repository.RoomDocumentRepository
import com.manihq.docmind.data.storage.FileStorage
import com.manihq.docmind.domain.ai.LlmMessage
import com.manihq.docmind.domain.ai.LlmRequest
import com.manihq.docmind.domain.ai.LlmRole
import com.manihq.docmind.domain.ai.LlmTask
import com.manihq.docmind.domain.model.ChatMessage
import com.manihq.docmind.domain.model.Citation
import com.manihq.docmind.domain.model.EvidenceLevel
import com.manihq.docmind.domain.model.MessageRole
import com.manihq.docmind.domain.util.DocError
import com.manihq.docmind.domain.util.DocException
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

@RunWith(AndroidJUnit4::class)
class ChatDataTest {
    private val request = LlmRequest("system", listOf(LlmMessage(LlmRole.USER, "hi")), LlmTask.RAG_ANSWER)

    @Test
    fun conversationRepositoryPersistsMessagesAndCitations() = runTest {
        val db = inMemoryDb()
        val clock = FakeClock()
        RoomDocumentRepository(db, FileStorage(context()), clock).insert(document("doc", name = "Handbook"))
        val repo = RoomConversationRepository(db, SeqIds("c"), clock)
        val conversation = repo.createConversation("doc", RoomConversationRepository.NEW_TITLE)
        repo.saveMessage(ChatMessage("u1", conversation.id, MessageRole.USER, "What is the leave policy?", 10))
        val answer = ChatMessage(
            "a1", conversation.id, MessageRole.ASSISTANT, "20 days [1]", 11,
            listOf(Citation("cit1", "a1", 1, "doc", "ignored", 3, "doc-c0", "Employees get 20 days.", 0.8f)),
            EvidenceLevel.STRONG, null, "Offline demo (mock AI)",
        )
        repo.saveMessage(answer)
        repo.saveMessage(answer.copy(content = "20 days of leave [1]")) // upsert replaces, citations not duplicated

        val messages = repo.observeMessages(conversation.id).first()
        assertEquals(2, messages.size)
        val saved = messages.last()
        assertEquals("20 days of leave [1]", saved.content)
        assertEquals(EvidenceLevel.STRONG, saved.evidence)
        assertEquals("Handbook", saved.citations.single().documentName)
        assertEquals(3, saved.citations.single().pageNumber)

        val conversations = repo.observeConversations("doc").first()
        assertEquals("What is the leave policy?", conversations.single().title)
        assertEquals("20 days of leave [1]", conversations.single().lastMessagePreview)

        repo.deleteConversation(conversation.id)
        assertTrue(repo.getMessages(conversation.id).isEmpty())
        db.close()
    }

    @Test
    fun backendStreamsNdjsonDeltas() = runTest {
        var body = ""
        val client = createHttpClient(MockEngine { req ->
            assertEquals("https://api.example.com/v1/chat/stream", req.url.toString())
            body = req.body.toByteArray().decodeToString()
            respond("{\"delta\":\"Hello \"}\n\n{\"delta\":\"world\"}\n{\"done\":true}\n{\"delta\":\"ignored\"}\n", HttpStatusCode.OK)
        })
        val text = BackendLlmClient(client, "https://api.example.com/").stream(request).toList()
        assertEquals(listOf("Hello ", "world"), text)
        assertTrue(body.contains("\"system\":\"system\"") && body.contains("\"role\":\"user\""))
    }

    @Test
    fun backendErrorsBecomeDocErrors() = runTest {
        val client = createHttpClient(MockEngine { respondError(HttpStatusCode.TooManyRequests) })
        val error = assertFailsWith<DocException> { BackendLlmClient(client, "https://api.example.com").stream(request).toList() }
        assertIs<DocError.Ai>(error.error)
        assertTrue(error.error.message.contains("rate limited"))
        val streamError = createHttpClient(MockEngine { respond("{\"error\":\"quota\"}\n", HttpStatusCode.OK) })
        assertIs<DocError.Ai>(assertFailsWith<DocException> { BackendLlmClient(streamError, "https://x.test").stream(request).toList() }.error)
    }

    @Test
    fun geminiDevParsesServerSentEvents() = runTest {
        val client = createHttpClient(MockEngine { req ->
            assertTrue(req.url.toString().endsWith(":streamGenerateContent?alt=sse"))
            assertEquals("dev-key", req.headers["x-goog-api-key"])
            respond(
                "data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"Hi\"}],\"role\":\"model\"}}]}\n\n" +
                    "data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\" there\"}],\"role\":\"model\"},\"finishReason\":\"STOP\"}]}\n\n",
                HttpStatusCode.OK,
            )
        })
        assertEquals("Hi there", GeminiDevLlmClient(client, "dev-key", "gemini-2.0-flash").stream(request).toList().joinToString(""))
    }
}
