package com.manihq.docmind.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface DocumentDao {
    @Query(
        """SELECT * FROM documents
           WHERE (:query = '' OR name LIKE '%' || :query || '%')
             AND (:type IS NULL OR type = :type)
             AND (:favoritesOnly = 0 OR isFavorite = 1)
           ORDER BY
             CASE WHEN :sort = 'NAME' THEN name END COLLATE NOCASE ASC,
             CASE WHEN :sort = 'SIZE' THEN size END DESC,
             importedAt DESC""",
    )
    fun observe(query: String, type: String?, favoritesOnly: Boolean, sort: String): Flow<List<DocumentEntity>>

    @Query("SELECT * FROM documents WHERE id = :id")
    fun observeById(id: String): Flow<DocumentEntity?>

    @Query("SELECT * FROM documents WHERE lastOpenedAt IS NOT NULL ORDER BY lastOpenedAt DESC LIMIT :limit")
    fun observeRecentlyOpened(limit: Int): Flow<List<DocumentEntity>>

    @Query("SELECT * FROM documents WHERE id = :id")
    suspend fun getById(id: String): DocumentEntity?

    @Query("SELECT * FROM documents WHERE contentHash = :hash LIMIT 1")
    suspend fun getByHash(hash: String): DocumentEntity?

    @Query("SELECT * FROM documents")
    suspend fun getAll(): List<DocumentEntity>

    @Query("SELECT * FROM documents WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<String>): List<DocumentEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: DocumentEntity)

    @Query("UPDATE documents SET name = :name, updatedAt = :now WHERE id = :id")
    suspend fun rename(id: String, name: String, now: Long): Int

    @Query("UPDATE documents SET isFavorite = :favorite WHERE id = :id")
    suspend fun setFavorite(id: String, favorite: Boolean)

    @Query("UPDATE documents SET lastOpenedAt = :now WHERE id = :id")
    suspend fun markOpened(id: String, now: Long)

    @Query("UPDATE documents SET status = :status, progress = :progress, errorMessage = :error, updatedAt = :now WHERE id = :id")
    suspend fun updateStatus(id: String, status: String, progress: Float, error: String?, now: Long)

    @Query("UPDATE documents SET pageCount = :pageCount, updatedAt = :now WHERE id = :id")
    suspend fun updatePageCount(id: String, pageCount: Int, now: Long)

    @Query("DELETE FROM documents WHERE id = :id")
    suspend fun delete(id: String): Int

    @Query("DELETE FROM documents")
    suspend fun deleteAll()

    @Query("SELECT COUNT(*) FROM documents")
    fun observeCount(): Flow<Int>
}

@Dao
interface ContentDao {
    @Query("SELECT * FROM document_pages WHERE documentId = :documentId ORDER BY pageNumber")
    fun observePages(documentId: String): Flow<List<DocumentPageEntity>>

    @Query("SELECT * FROM document_pages WHERE documentId = :documentId ORDER BY pageNumber")
    suspend fun getPages(documentId: String): List<DocumentPageEntity>

    @Query("DELETE FROM document_pages WHERE documentId = :documentId")
    suspend fun deletePages(documentId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPages(pages: List<DocumentPageEntity>)

    @Query("SELECT * FROM document_chunks WHERE documentId = :documentId ORDER BY chunkIndex")
    suspend fun getChunks(documentId: String): List<DocumentChunkEntity>

    @Query("SELECT * FROM document_chunks WHERE id IN (:ids)")
    suspend fun getChunksByIds(ids: List<String>): List<DocumentChunkEntity>

    @Query("DELETE FROM document_chunks WHERE documentId = :documentId")
    suspend fun deleteChunks(documentId: String)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertChunks(chunks: List<DocumentChunkEntity>)

    /** Keyword search over chunk text (case-insensitive for ASCII), optionally within one document. */
    @Query(
        """SELECT * FROM document_chunks
           WHERE content LIKE '%' || :query || '%' AND (:documentId IS NULL OR documentId = :documentId)
           ORDER BY documentId, chunkIndex LIMIT :limit""",
    )
    suspend fun searchChunks(query: String, documentId: String?, limit: Int): List<DocumentChunkEntity>
}

@Dao
interface EmbeddingDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(embeddings: List<EmbeddingEntity>)

    @Query("SELECT DISTINCT documentId FROM embeddings WHERE modelId = :modelId AND (:documentIdsEmpty = 1 OR documentId IN (:documentIds))")
    suspend fun documentsWithVectors(modelId: String, documentIds: List<String>, documentIdsEmpty: Boolean): List<String>

    @Query("SELECT * FROM embeddings WHERE modelId = :modelId AND documentId IN (:documentIds)")
    suspend fun getForDocuments(modelId: String, documentIds: List<String>): List<EmbeddingEntity>

    @Query("DELETE FROM embeddings WHERE documentId = :documentId")
    suspend fun deleteForDocument(documentId: String)

    @Query("SELECT COUNT(*) FROM embeddings WHERE documentId = :documentId AND modelId = :modelId")
    suspend fun countForDocument(documentId: String, modelId: String): Int
}

data class MessageWithCitations(
    @androidx.room.Embedded val message: ChatMessageEntity,
    @androidx.room.Relation(parentColumn = "id", entityColumn = "messageId") val citations: List<CitationEntity>,
)

data class ConversationWithPreview(
    @androidx.room.Embedded val conversation: ConversationEntity,
    val lastMessage: String?,
)

@Dao
interface ChatDao {
    @Query(
        """SELECT c.*, (SELECT content FROM chat_messages m WHERE m.conversationId = c.id ORDER BY createdAt DESC LIMIT 1) AS lastMessage
           FROM conversations c WHERE (:documentId IS NULL OR c.documentId = :documentId) ORDER BY c.updatedAt DESC LIMIT :limit""",
    )
    fun observeConversations(documentId: String?, limit: Int): Flow<List<ConversationWithPreview>>

    @Query("SELECT * FROM conversations WHERE id = :id")
    suspend fun getConversation(id: String): ConversationEntity?

    @Query("SELECT * FROM conversations WHERE id = :id")
    fun observeConversation(id: String): Flow<ConversationEntity?>

    @Insert
    suspend fun insertConversation(conversation: ConversationEntity)

    @Query("UPDATE conversations SET updatedAt = :now, title = :title WHERE id = :id")
    suspend fun touchConversation(id: String, title: String, now: Long)

    @Query("DELETE FROM conversations WHERE id = :id")
    suspend fun deleteConversation(id: String)

    @Query("DELETE FROM conversations")
    suspend fun deleteAllConversations()

    @Transaction
    @Query("SELECT * FROM chat_messages WHERE conversationId = :conversationId ORDER BY createdAt")
    fun observeMessages(conversationId: String): Flow<List<MessageWithCitations>>

    @Transaction
    @Query("SELECT * FROM chat_messages WHERE conversationId = :conversationId ORDER BY createdAt")
    suspend fun getMessages(conversationId: String): List<MessageWithCitations>

    @Upsert
    suspend fun upsertMessage(message: ChatMessageEntity)

    @Query("DELETE FROM chat_messages WHERE id = :id")
    suspend fun deleteMessage(id: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCitations(citations: List<CitationEntity>)

    @Query("DELETE FROM citations WHERE messageId = :messageId")
    suspend fun deleteCitations(messageId: String)
}

@Dao
interface StudyDao {
    @Query("SELECT * FROM summaries WHERE documentId = :documentId ORDER BY createdAt DESC")
    fun observeSummaries(documentId: String): Flow<List<SummaryEntity>>

    @Query("SELECT * FROM summaries WHERE documentId = :documentId AND type = :type")
    suspend fun getSummary(documentId: String, type: String): SummaryEntity?

    @Upsert
    suspend fun upsertSummary(summary: SummaryEntity)

    @Query("SELECT * FROM flashcards WHERE documentId = :documentId ORDER BY position")
    fun observeFlashcards(documentId: String): Flow<List<FlashcardEntity>>

    @Query("DELETE FROM flashcards WHERE documentId = :documentId")
    suspend fun deleteFlashcards(documentId: String)

    @Insert
    suspend fun insertFlashcards(cards: List<FlashcardEntity>)

    @Query("UPDATE flashcards SET status = :status WHERE id = :id")
    suspend fun setFlashcardStatus(id: String, status: String)

    @Query("SELECT * FROM quizzes WHERE documentId = :documentId ORDER BY createdAt DESC")
    fun observeQuizzes(documentId: String): Flow<List<QuizEntity>>

    @Query("SELECT * FROM quizzes WHERE id = :id")
    suspend fun getQuiz(id: String): QuizEntity?

    @Query("SELECT * FROM quiz_questions WHERE quizId = :quizId ORDER BY position")
    suspend fun getQuizQuestions(quizId: String): List<QuizQuestionEntity>

    @Insert
    suspend fun insertQuiz(quiz: QuizEntity)

    @Insert
    suspend fun insertQuizQuestions(questions: List<QuizQuestionEntity>)
}
