package com.manihq.docmind

import com.manihq.docmind.domain.ingestion.ProcessingScheduler
import com.manihq.docmind.domain.model.Document
import com.manihq.docmind.domain.model.DocumentFilter
import com.manihq.docmind.domain.model.DocumentSort
import com.manihq.docmind.domain.model.DocumentStatus
import com.manihq.docmind.domain.model.DocumentType
import com.manihq.docmind.domain.repository.DocumentImporter
import com.manihq.docmind.domain.repository.DocumentRepository
import com.manihq.docmind.domain.repository.ImportResult
import com.manihq.docmind.domain.util.DocError
import com.manihq.docmind.domain.util.Outcome
import com.manihq.docmind.feature.library.LibraryViewModel
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

fun doc(id: String, status: DocumentStatus = DocumentStatus.READY) = Document(
    id, "Doc $id", "/tmp/$id.pdf", "application/pdf", DocumentType.PDF, 1000, 2, status, 0f, null, false, "h$id", 1, 1, null,
)

class LibraryViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val filters = mutableListOf<DocumentFilter>()
    private val repository = mockk<DocumentRepository>(relaxed = true) {
        val f = slot<DocumentFilter>()
        every { observeDocuments(capture(f)) } answers { filters += f.captured; flowOf(listOf(doc("a"))) }
    }
    private val importer = mockk<DocumentImporter>()
    private val scheduler = mockk<ProcessingScheduler>(relaxed = true)

    @Test
    fun importEnqueuesNewDocumentsAndReportsDuplicatesAndErrors() = runTest {
        coEvery { importer.import("new") } returns Outcome.Success(ImportResult(doc("n", DocumentStatus.IMPORTED), isDuplicate = false))
        coEvery { importer.import("dup") } returns Outcome.Success(ImportResult(doc("a"), isDuplicate = true))
        coEvery { importer.import("big") } returns Outcome.Failure(DocError.TooLarge())
        val vm = LibraryViewModel(repository, importer, scheduler)

        vm.import(listOf("new", "dup", "big"))
        advanceUntilIdle()

        verify(exactly = 1) { scheduler.enqueue("n") }
        verify(exactly = 0) { scheduler.enqueue("a") }
        val message = vm.messages.value!!
        assertTrue(message.contains("Imported 1 document"), message)
        assertTrue(message.contains("already in your library"), message)
        assertTrue(message.contains(DocError.TooLarge().message), message)
        vm.messageShown()
        assertEquals(null, vm.messages.value)
    }

    @Test
    fun filterChangesQueryTheRepository() = runTest {
        val vm = LibraryViewModel(repository, importer, scheduler)
        backgroundScope.launch { vm.state.collect {} }
        advanceUntilIdle()
        assertEquals(listOf("a"), vm.state.value.documents.map { it.id })

        vm.setSort(DocumentSort.NAME)
        vm.toggleFavoritesOnly()
        vm.setType(DocumentType.IMAGE)
        advanceUntilIdle()
        val last = filters.last()
        assertEquals(DocumentSort.NAME, last.sort)
        assertTrue(last.favoritesOnly)
        assertEquals(DocumentType.IMAGE, last.type)
    }

    @Test
    fun deleteCancelsProcessingFirst() = runTest {
        coEvery { repository.delete("a") } returns Outcome.Success(Unit)
        val vm = LibraryViewModel(repository, importer, scheduler)
        vm.delete(doc("a"))
        advanceUntilIdle()
        verify { scheduler.cancel("a") }
        coVerify { repository.delete("a") }
        assertTrue(vm.messages.value!!.startsWith("Deleted"))
    }
}
