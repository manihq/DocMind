package com.manihq.docmind.domain.model

enum class MessageRole { USER, ASSISTANT }

/** How well the answer is supported by retrieved evidence. A similarity score is not a guarantee of truth. */
enum class EvidenceLevel { STRONG, PARTIAL, INSUFFICIENT }

data class Citation(
    val id: String,
    val messageId: String,
    /** 1-based marker as it appears in the answer text, e.g. [1]. */
    val marker: Int,
    val documentId: String,
    val documentName: String,
    val pageNumber: Int,
    val chunkId: String,
    val excerpt: String,
    val score: Float,
)

data class ChatMessage(
    val id: String,
    val conversationId: String,
    val role: MessageRole,
    val content: String,
    val createdAt: Long,
    val citations: List<Citation> = emptyList(),
    val evidence: EvidenceLevel? = null,
    /** Set when generation failed or was stopped; the partial content is kept. */
    val errorMessage: String? = null,
    val providerLabel: String? = null,
)

data class Conversation(
    val id: String,
    /** Null means "all documents". */
    val documentId: String?,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
    val lastMessagePreview: String? = null,
)
