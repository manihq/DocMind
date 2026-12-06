package com.manihq.docmind.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manihq.docmind.data.db.ChatMessageEntity
import com.manihq.docmind.data.db.CitationEntity
import com.manihq.docmind.data.db.ConversationEntity
import com.manihq.docmind.data.db.DocMindDatabase
import com.manihq.docmind.data.repository.RoomDocumentRepository
import com.manihq.docmind.data.storage.FileStorage
import com.manihq.docmind.domain.model.DocumentChunk
import com.manihq.docmind.domain.model.DocumentFilter
import com.manihq.docmind.domain.model.DocumentPage
import com.manihq.docmind.domain.model.DocumentSort
import com.manihq.docmind.domain.model.DocumentStatus
import com.manihq.docmind.domain.model.DocumentType
import com.manihq.docmind.domain.util.DocError
import com.manihq.docmind.domain.util.Outcome
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(AndroidJUnit4::class)
class DocumentRepositoryTest {
    private val db: DocMindDatabase = inMemoryDb()
    private val repo = RoomDocumentRepository(db, FileStorage(context()), FakeClock())

    @After fun close() = db.close()

    @Test
    fun insertObserveAndUpdate() = runTest {
        repo.insert(document("a", name = "Contract"))
        repo.updateStatus("a", DocumentStatus.EXTRACTING, progress = 0.5f)
        repo.setFavorite("a", true)
        val doc = repo.observeDocument("a").first()!!
        assertEquals(DocumentStatus.EXTRACTING, doc.status)
        assertEquals(0.5f, doc.progress)
        assertTrue(doc.isFavorite)
    }

    @Test
    fun duplicateContentHashIsRejectedByTheSchema() = runTest {
        repo.insert(document("a", hash = "same"))
        assertIs<Outcome.Failure>(repo.insert(document("b", hash = "same")))
        assertEquals("a", repo.findByHash("same")?.id)
    }

    @Test
    fun renameValidatesAndReportsMissing() = runTest {
        repo.insert(document("a"))
        assertIs<DocError.Validation>(repo.rename("a", "   ").errorOrNull())
        assertIs<DocError.NotFound>(repo.rename("missing", "New").errorOrNull())
        assertIs<Outcome.Success<Unit>>(repo.rename("a", "  Renamed "))
        assertEquals("Renamed", repo.getDocument("a")?.name)
    }

    @Test
    fun filterSearchFavoritesTypeAndSort() = runTest {
        repo.insert(document("a", name = "beta notes", size = 10, importedAt = 1))
        repo.insert(document("b", name = "Alpha report", size = 30, importedAt = 2, type = DocumentType.PDF))
        repo.insert(document("c", name = "gamma", size = 20, importedAt = 3))
        repo.setFavorite("c", true)

        assertEquals(listOf("c", "b", "a"), repo.observeDocuments().first().map { it.id })
        assertEquals(listOf("b", "a", "c"), repo.observeDocuments(DocumentFilter(sort = DocumentSort.NAME)).first().map { it.id })
        assertEquals(listOf("b", "c", "a"), repo.observeDocuments(DocumentFilter(sort = DocumentSort.SIZE)).first().map { it.id })
        assertEquals(listOf("b"), repo.observeDocuments(DocumentFilter(query = "report")).first().map { it.id })
        assertEquals(listOf("c"), repo.observeDocuments(DocumentFilter(favoritesOnly = true)).first().map { it.id })
        assertEquals(listOf("b"), repo.observeDocuments(DocumentFilter(type = DocumentType.PDF)).first().map { it.id })
    }

    @Test
    fun pagesAndChunksAreStoredInOrderAndReplacedOnReindex() = runTest {
        repo.insert(document("a"))
        repo.savePages("a", listOf(DocumentPage("a", 2, "two", false), DocumentPage("a", 1, "one", true)), pageCount = 2)
        assertEquals(listOf(1, 2), repo.getPages("a").map { it.pageNumber })
        assertEquals(2, repo.getDocument("a")?.pageCount)

        repo.saveChunks("a", listOf(DocumentChunk("c1", "a", 1, 0, "one", 0, 3), DocumentChunk("c2", "a", 2, 1, "two", 0, 3)))
        repo.saveChunks("a", listOf(DocumentChunk("c3", "a", 1, 0, "fresh", 0, 5)))
        assertEquals(listOf("c3"), repo.getChunks("a").map { it.id })
        assertEquals(listOf("c3"), repo.getChunksByIds(listOf("c1", "c3")).map { it.id })
    }

    @Test
    fun deletingADocumentCascadesToContentConversationsAndCitations() = runTest {
        repo.insert(document("a"))
        repo.savePages("a", listOf(DocumentPage("a", 1, "text", false)), 1)
        repo.saveChunks("a", listOf(DocumentChunk("c1", "a", 1, 0, "text", 0, 4)))
        val chat = db.chatDao()
        chat.insertConversation(ConversationEntity("conv", "a", "Chat", 1, 1))
        chat.upsertMessage(ChatMessageEntity("m1", "conv", "ASSISTANT", "Answer [1]", 2, "STRONG", null, "Mock"))
        chat.insertCitations(listOf(CitationEntity("cit", "m1", 1, "a", 1, "c1", "text", 0.9f)))
        assertEquals(1, chat.getMessages("conv").single().citations.size)

        assertIs<Outcome.Success<Unit>>(repo.delete("a"))

        assertNull(repo.getDocument("a"))
        assertTrue(repo.getPages("a").isEmpty())
        assertTrue(repo.getChunks("a").isEmpty())
        assertNull(chat.getConversation("conv"))
        assertTrue(chat.getMessages("conv").isEmpty())
        assertIs<DocError.NotFound>(repo.delete("a").errorOrNull())
    }

    @Test
    fun conversationMessagesPersistWithCitations() = runTest {
        repo.insert(document("a"))
        repo.saveChunks("a", listOf(DocumentChunk("c1", "a", 3, 0, "evidence", 0, 8)))
        val chat = db.chatDao()
        chat.insertConversation(ConversationEntity("conv", "a", "Chat", 1, 1))
        chat.upsertMessage(ChatMessageEntity("u1", "conv", "USER", "Question?", 2, null, null, null))
        chat.upsertMessage(ChatMessageEntity("m1", "conv", "ASSISTANT", "Partial", 3, null, null, "Mock"))
        chat.upsertMessage(ChatMessageEntity("m1", "conv", "ASSISTANT", "Final answer [1]", 3, "STRONG", null, "Mock"))
        chat.insertCitations(listOf(CitationEntity("cit", "m1", 1, "a", 3, "c1", "evidence", 0.8f)))

        val messages = chat.observeMessages("conv").first()
        assertEquals(listOf("Question?", "Final answer [1]"), messages.map { it.message.content })
        assertEquals(3, messages.last().citations.single().pageNumber)
        assertEquals("Final answer [1]", chat.observeConversations(null, 10).first().single().lastMessage)
    }
}
