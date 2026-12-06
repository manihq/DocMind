package com.manihq.docmind.domain.repository

import com.manihq.docmind.domain.model.Document
import com.manihq.docmind.domain.model.DocumentChunk
import com.manihq.docmind.domain.model.DocumentFilter
import com.manihq.docmind.domain.model.DocumentPage
import com.manihq.docmind.domain.model.DocumentStatus
import com.manihq.docmind.domain.util.Outcome
import kotlinx.coroutines.flow.Flow

interface DocumentRepository {
    fun observeDocuments(filter: DocumentFilter = DocumentFilter()): Flow<List<Document>>
    fun observeDocument(id: String): Flow<Document?>
    fun observeRecentlyOpened(limit: Int): Flow<List<Document>>
    fun observePages(documentId: String): Flow<List<DocumentPage>>
    suspend fun getDocument(id: String): Document?
    suspend fun getPages(documentId: String): List<DocumentPage>
    suspend fun getChunks(documentId: String): List<DocumentChunk>
    suspend fun getChunksByIds(ids: List<String>): List<DocumentChunk>
    suspend fun findByHash(hash: String): Document?

    suspend fun insert(document: Document): Outcome<Document>
    suspend fun rename(id: String, name: String): Outcome<Unit>
    suspend fun setFavorite(id: String, favorite: Boolean)
    suspend fun markOpened(id: String)
    suspend fun updateStatus(id: String, status: DocumentStatus, progress: Float = 0f, error: String? = null)
    suspend fun savePages(documentId: String, pages: List<DocumentPage>, pageCount: Int)
    suspend fun saveChunks(documentId: String, chunks: List<DocumentChunk>)
    /** Removes the document row (cascading to pages, chunks, embeddings, summaries, study items) and its file. */
    suspend fun delete(id: String): Outcome<Unit>
    suspend fun deleteAll(): Outcome<Unit>
    suspend fun storageBytes(): Long
}
