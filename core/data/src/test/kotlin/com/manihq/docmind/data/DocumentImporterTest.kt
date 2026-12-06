package com.manihq.docmind.data

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manihq.docmind.data.ingestion.AndroidDocumentImporter
import com.manihq.docmind.data.repository.RoomDocumentRepository
import com.manihq.docmind.data.storage.FileStorage
import com.manihq.docmind.domain.model.DocumentStatus
import com.manihq.docmind.domain.model.DocumentType
import com.manihq.docmind.domain.util.DocError
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

@RunWith(AndroidJUnit4::class)
class DocumentImporterTest {
    private val db = inMemoryDb()
    private val storage = FileStorage(context())
    private val repo = RoomDocumentRepository(db, storage, FakeClock())
    private val importer = AndroidDocumentImporter(context().contentResolver, storage, repo, SeqIds("doc"), FakeClock())

    @After fun close() { db.close(); storage.deleteAll() }

    private fun source(name: String, content: String): String =
        Uri.fromFile(File(context().cacheDir, name).apply { writeText(content) }).toString()

    @Test
    fun importsIntoAppStorageWithMetadata() = runTest {
        val result = importer.import(source("Lecture notes.txt", "Photosynthesis converts light into chemical energy.")).getOrNull()!!
        val doc = result.document
        assertFalse(result.isDuplicate)
        assertEquals("Lecture notes", doc.name)
        assertEquals(DocumentType.TEXT, doc.type)
        assertEquals(DocumentStatus.IMPORTED, doc.status)
        assertTrue(File(doc.filePath).exists())
        assertTrue(doc.filePath.startsWith(storage.documentsDir.absolutePath))
        assertEquals(64, doc.contentHash.length)
    }

    @Test
    fun identicalContentIsNotImportedTwice() = runTest {
        val first = importer.import(source("a.txt", "same content")).getOrNull()!!
        val second = importer.import(source("b.txt", "same content")).getOrNull()!!
        assertTrue(second.isDuplicate)
        assertEquals(first.document.id, second.document.id)
        assertEquals(1, storage.documentsDir.listFiles()!!.size)
    }

    @Test
    fun unsupportedTypesAreRejected() = runTest {
        assertIs<DocError.Unsupported>(importer.import(source("slides.pptx", "x")).errorOrNull())
    }
}
