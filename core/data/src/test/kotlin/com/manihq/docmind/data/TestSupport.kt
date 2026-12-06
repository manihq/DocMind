package com.manihq.docmind.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.manihq.docmind.data.db.DocMindDatabase
import com.manihq.docmind.domain.model.Document
import com.manihq.docmind.domain.model.DocumentStatus
import com.manihq.docmind.domain.model.DocumentType
import com.manihq.docmind.domain.util.Clock
import com.manihq.docmind.domain.util.IdGenerator

class FakeClock(var time: Long = 1_000L) : Clock { override fun now(): Long = time++ }

class SeqIds(private val prefix: String = "id") : IdGenerator {
    private var n = 0
    override fun newId(): String = "$prefix-${++n}"
}

fun context(): Context = ApplicationProvider.getApplicationContext()

fun inMemoryDb(): DocMindDatabase =
    Room.inMemoryDatabaseBuilder(context(), DocMindDatabase::class.java).allowMainThreadQueries().build()

fun document(id: String, name: String = "Doc $id", hash: String = "hash-$id", type: DocumentType = DocumentType.TEXT, size: Long = 100, importedAt: Long = 1) = Document(
    id = id, name = name, filePath = "/nonexistent/$id.txt", mimeType = "text/plain", type = type, sizeBytes = size, pageCount = 0,
    status = DocumentStatus.IMPORTED, progress = 0f, errorMessage = null, isFavorite = false, contentHash = hash,
    importedAt = importedAt, updatedAt = importedAt, lastOpenedAt = null,
)
