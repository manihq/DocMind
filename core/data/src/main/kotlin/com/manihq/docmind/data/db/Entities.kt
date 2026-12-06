package com.manihq.docmind.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "documents",
    indices = [Index(value = ["contentHash"], unique = true), Index("status"), Index("importedAt")],
)
data class DocumentEntity(
    @PrimaryKey val id: String,
    val name: String,
    val filePath: String,
    val mimeType: String,
    val type: String,
    val size: Long,
    val pageCount: Int,
    val status: String,
    val progress: Float,
    val errorMessage: String?,
    val isFavorite: Boolean,
    val contentHash: String,
    val importedAt: Long,
    val updatedAt: Long,
    val lastOpenedAt: Long?,
)

@Entity(
    tableName = "document_pages",
    foreignKeys = [ForeignKey(entity = DocumentEntity::class, parentColumns = ["id"], childColumns = ["documentId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["documentId", "pageNumber"], unique = true)],
)
data class DocumentPageEntity(
    @PrimaryKey val id: String,
    val documentId: String,
    val pageNumber: Int,
    val extractedText: String,
    val usedOcr: Boolean,
)

@Entity(
    tableName = "document_chunks",
    foreignKeys = [ForeignKey(entity = DocumentEntity::class, parentColumns = ["id"], childColumns = ["documentId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["documentId", "chunkIndex"], unique = true), Index("documentId", "pageNumber")],
)
data class DocumentChunkEntity(
    @PrimaryKey val id: String,
    val documentId: String,
    val pageNumber: Int,
    val chunkIndex: Int,
    val content: String,
    val startOffset: Int,
    val endOffset: Int,
)

/** One vector per chunk per embedding model. [documentId] is denormalised so search can filter without a join. */
@Entity(
    tableName = "embeddings",
    foreignKeys = [
        ForeignKey(entity = DocumentChunkEntity::class, parentColumns = ["id"], childColumns = ["chunkId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = DocumentEntity::class, parentColumns = ["id"], childColumns = ["documentId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index(value = ["chunkId", "modelId"], unique = true), Index("documentId", "modelId")],
)
data class EmbeddingEntity(
    @PrimaryKey val id: String,
    val chunkId: String,
    val documentId: String,
    /** Little-endian float32 vector, L2-normalised. */
    val vectorData: ByteArray,
    val dimensions: Int,
    val modelId: String,
) {
    override fun equals(other: Any?): Boolean = other is EmbeddingEntity && other.id == id
    override fun hashCode(): Int = id.hashCode()
}

@Entity(
    tableName = "conversations",
    foreignKeys = [ForeignKey(entity = DocumentEntity::class, parentColumns = ["id"], childColumns = ["documentId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("documentId"), Index("updatedAt")],
)
data class ConversationEntity(
    @PrimaryKey val id: String,
    val documentId: String?,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "chat_messages",
    foreignKeys = [ForeignKey(entity = ConversationEntity::class, parentColumns = ["id"], childColumns = ["conversationId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("conversationId", "createdAt")],
)
data class ChatMessageEntity(
    @PrimaryKey val id: String,
    val conversationId: String,
    val role: String,
    val content: String,
    val createdAt: Long,
    val evidence: String?,
    val errorMessage: String?,
    val providerLabel: String?,
)

/**
 * A source reference attached to an assistant message. The excerpt is stored so citations stay readable even if the
 * document is later re-indexed; documentId cascades so deleting a document removes its citations.
 */
@Entity(
    tableName = "citations",
    foreignKeys = [
        ForeignKey(entity = ChatMessageEntity::class, parentColumns = ["id"], childColumns = ["messageId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = DocumentEntity::class, parentColumns = ["id"], childColumns = ["documentId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("messageId"), Index("documentId"), Index("chunkId")],
)
data class CitationEntity(
    @PrimaryKey val id: String,
    val messageId: String,
    val marker: Int,
    val documentId: String,
    val pageNumber: Int,
    val chunkId: String,
    val excerpt: String,
    val score: Float,
)

@Entity(
    tableName = "summaries",
    foreignKeys = [ForeignKey(entity = DocumentEntity::class, parentColumns = ["id"], childColumns = ["documentId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["documentId", "type"], unique = true)],
)
data class SummaryEntity(
    @PrimaryKey val id: String,
    val documentId: String,
    val content: String,
    val type: String,
    val createdAt: Long,
    val providerLabel: String,
)

@Entity(
    tableName = "flashcards",
    foreignKeys = [ForeignKey(entity = DocumentEntity::class, parentColumns = ["id"], childColumns = ["documentId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("documentId")],
)
data class FlashcardEntity(
    @PrimaryKey val id: String,
    val documentId: String,
    val question: String,
    val answer: String,
    val difficulty: String,
    val sourcePage: Int?,
    val status: String,
    val position: Int,
)

@Entity(
    tableName = "quizzes",
    foreignKeys = [ForeignKey(entity = DocumentEntity::class, parentColumns = ["id"], childColumns = ["documentId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("documentId")],
)
data class QuizEntity(
    @PrimaryKey val id: String,
    val documentId: String,
    val title: String,
    val difficulty: String,
    val createdAt: Long,
)

@Entity(
    tableName = "quiz_questions",
    foreignKeys = [ForeignKey(entity = QuizEntity::class, parentColumns = ["id"], childColumns = ["quizId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("quizId", "position")],
)
data class QuizQuestionEntity(
    @PrimaryKey val id: String,
    val quizId: String,
    val question: String,
    /** JSON array of options. */
    val options: String,
    val correctAnswer: Int,
    val explanation: String,
    val sourcePage: Int?,
    val position: Int,
)
