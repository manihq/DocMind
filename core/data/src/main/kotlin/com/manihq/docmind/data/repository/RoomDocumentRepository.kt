package com.manihq.docmind.data.repository

import androidx.room.withTransaction
import com.manihq.docmind.data.db.DocMindDatabase
import com.manihq.docmind.data.db.toDomain
import com.manihq.docmind.data.db.toEntity
import com.manihq.docmind.data.storage.FileStorage
import com.manihq.docmind.domain.model.Document
import com.manihq.docmind.domain.model.DocumentChunk
import com.manihq.docmind.domain.model.DocumentFilter
import com.manihq.docmind.domain.model.DocumentPage
import com.manihq.docmind.domain.model.DocumentStatus
import com.manihq.docmind.domain.repository.DocumentRepository
import com.manihq.docmind.domain.util.Clock
import com.manihq.docmind.domain.util.DocError
import com.manihq.docmind.domain.util.Outcome
import com.manihq.docmind.domain.util.outcomeOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File

class RoomDocumentRepository(
    private val db: DocMindDatabase,
    private val files: FileStorage,
    private val clock: Clock,
) : DocumentRepository {

    private val documents = db.documentDao()
    private val content = db.contentDao()

    override fun observeDocuments(filter: DocumentFilter): Flow<List<Document>> =
        documents.observe(filter.query.trim(), filter.type?.name, filter.favoritesOnly, filter.sort.name).map { list -> list.map { it.toDomain() } }

    override fun observeDocument(id: String): Flow<Document?> = documents.observeById(id).map { it?.toDomain() }
    override fun observeRecentlyOpened(limit: Int): Flow<List<Document>> = documents.observeRecentlyOpened(limit).map { list -> list.map { it.toDomain() } }
    override fun observePages(documentId: String): Flow<List<DocumentPage>> = content.observePages(documentId).map { list -> list.map { it.toDomain() } }

    override suspend fun getDocument(id: String): Document? = documents.getById(id)?.toDomain()
    override suspend fun getPages(documentId: String): List<DocumentPage> = content.getPages(documentId).map { it.toDomain() }
    override suspend fun getChunks(documentId: String): List<DocumentChunk> = content.getChunks(documentId).map { it.toDomain() }
    override suspend fun getChunksByIds(ids: List<String>): List<DocumentChunk> =
        if (ids.isEmpty()) emptyList() else ids.chunked(MAX_SQL_ARGS).flatMap { content.getChunksByIds(it) }.map { it.toDomain() }
    override suspend fun findByHash(hash: String): Document? = documents.getByHash(hash)?.toDomain()

    override suspend fun insert(document: Document): Outcome<Document> = outcomeOf({ DocError.Database(cause = it) }) {
        documents.insert(document.toEntity())
        document
    }

    override suspend fun rename(id: String, name: String): Outcome<Unit> {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return Outcome.Failure(DocError.Validation("Enter a name."))
        if (trimmed.length > 120) return Outcome.Failure(DocError.Validation("Keep the name under 120 characters."))
        return outcomeOf({ DocError.Database(cause = it) }) {
            if (documents.rename(id, trimmed, clock.now()) == 0) throw com.manihq.docmind.domain.util.DocException(DocError.NotFound())
        }
    }

    override suspend fun setFavorite(id: String, favorite: Boolean) = documents.setFavorite(id, favorite)
    override suspend fun markOpened(id: String) = documents.markOpened(id, clock.now())

    override suspend fun updateStatus(id: String, status: DocumentStatus, progress: Float, error: String?) =
        documents.updateStatus(id, status.name, progress.coerceIn(0f, 1f), error, clock.now())

    override suspend fun savePages(documentId: String, pages: List<DocumentPage>, pageCount: Int) {
        db.withTransaction {
            content.deletePages(documentId)
            content.insertPages(pages.map { it.toEntity() })
            documents.updatePageCount(documentId, pageCount, clock.now())
        }
    }

    override suspend fun saveChunks(documentId: String, chunks: List<DocumentChunk>) {
        db.withTransaction {
            // Removing old chunks cascades to their embeddings, so re-indexing never leaves stale vectors.
            content.deleteChunks(documentId)
            chunks.chunked(500).forEach { batch -> content.insertChunks(batch.map { it.toEntity() }) }
        }
    }

    override suspend fun delete(id: String): Outcome<Unit> = outcomeOf({ DocError.Database(cause = it) }) {
        val entity = documents.getById(id) ?: throw com.manihq.docmind.domain.util.DocException(DocError.NotFound())
        documents.delete(id)
        withContext(Dispatchers.IO) { files.delete(entity.filePath) }
    }

    override suspend fun deleteAll(): Outcome<Unit> = outcomeOf({ DocError.Database(cause = it) }) {
        documents.deleteAll()
        withContext(Dispatchers.IO) { files.deleteAll() }
    }

    override suspend fun storageBytes(): Long = withContext(Dispatchers.IO) {
        files.totalBytes() + (db.openHelper.readableDatabase.path?.let { File(it).length() } ?: 0L)
    }

    private companion object {
        const val MAX_SQL_ARGS = 900
    }
}
