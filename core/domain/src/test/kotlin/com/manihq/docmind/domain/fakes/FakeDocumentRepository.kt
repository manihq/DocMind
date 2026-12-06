package com.manihq.docmind.domain.fakes

import com.manihq.docmind.domain.model.Document
import com.manihq.docmind.domain.model.DocumentChunk
import com.manihq.docmind.domain.model.DocumentFilter
import com.manihq.docmind.domain.model.DocumentPage
import com.manihq.docmind.domain.model.DocumentStatus
import com.manihq.docmind.domain.model.DocumentType
import com.manihq.docmind.domain.repository.DocumentRepository
import com.manihq.docmind.domain.util.DocError
import com.manihq.docmind.domain.util.Outcome
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

fun testDocument(id: String, name: String = "Doc $id", type: DocumentType = DocumentType.PDF, status: DocumentStatus = DocumentStatus.READY) = Document(
    id, name, "/tmp/$id", "application/pdf", type, 1000, 1, status, 0f, null, false, "h-$id", 1, 1, null,
)

/** In-memory repository that records every status change, for asserting pipeline behaviour. */
class FakeDocumentRepository : DocumentRepository {
    val docs = MutableStateFlow<Map<String, Document>>(emptyMap())
    val pages = mutableMapOf<String, List<DocumentPage>>()
    val chunks = mutableMapOf<String, List<DocumentChunk>>()
    val statusLog = mutableListOf<Pair<DocumentStatus, Float>>()

    fun put(doc: Document) { docs.value = docs.value + (doc.id to doc) }

    override fun observeDocuments(filter: DocumentFilter): Flow<List<Document>> = docs.map { it.values.toList() }
    override fun observeDocument(id: String): Flow<Document?> = docs.map { it[id] }
    override fun observeRecentlyOpened(limit: Int): Flow<List<Document>> = docs.map { it.values.take(limit) }
    override fun observePages(documentId: String): Flow<List<DocumentPage>> = docs.map { pages[documentId].orEmpty() }
    override suspend fun getDocument(id: String) = docs.value[id]
    override suspend fun getPages(documentId: String) = pages[documentId].orEmpty()
    override suspend fun getChunks(documentId: String) = chunks[documentId].orEmpty()
    override suspend fun getChunksByIds(ids: List<String>) = chunks.values.flatten().filter { it.id in ids }
    override suspend fun findByHash(hash: String) = docs.value.values.firstOrNull { it.contentHash == hash }
    override suspend fun insert(document: Document): Outcome<Document> { put(document); return Outcome.Success(document) }
    override suspend fun rename(id: String, name: String): Outcome<Unit> {
        val doc = docs.value[id] ?: return Outcome.Failure(DocError.NotFound())
        put(doc.copy(name = name)); return Outcome.Success(Unit)
    }
    override suspend fun setFavorite(id: String, favorite: Boolean) { docs.value[id]?.let { put(it.copy(isFavorite = favorite)) } }
    override suspend fun markOpened(id: String) {}
    override suspend fun updateStatus(id: String, status: DocumentStatus, progress: Float, error: String?) {
        statusLog += status to progress
        docs.value[id]?.let { put(it.copy(status = status, progress = progress, errorMessage = error)) }
    }
    override suspend fun savePages(documentId: String, pages: List<DocumentPage>, pageCount: Int) {
        this.pages[documentId] = pages
        docs.value[documentId]?.let { put(it.copy(pageCount = pageCount)) }
    }
    override suspend fun saveChunks(documentId: String, chunks: List<DocumentChunk>) { this.chunks[documentId] = chunks }
    override suspend fun delete(id: String): Outcome<Unit> { docs.value = docs.value - id; return Outcome.Success(Unit) }
    override suspend fun deleteAll(): Outcome<Unit> { docs.value = emptyMap(); return Outcome.Success(Unit) }
    override suspend fun storageBytes(): Long = 0
}
