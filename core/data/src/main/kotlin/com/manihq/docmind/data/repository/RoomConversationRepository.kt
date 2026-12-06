package com.manihq.docmind.data.repository

import androidx.room.withTransaction
import com.manihq.docmind.data.db.ChatMessageEntity
import com.manihq.docmind.data.db.CitationEntity
import com.manihq.docmind.data.db.ConversationEntity
import com.manihq.docmind.data.db.DocMindDatabase
import com.manihq.docmind.data.db.MessageWithCitations
import com.manihq.docmind.data.db.enumOr
import com.manihq.docmind.domain.model.ChatMessage
import com.manihq.docmind.domain.model.Citation
import com.manihq.docmind.domain.model.Conversation
import com.manihq.docmind.domain.model.EvidenceLevel
import com.manihq.docmind.domain.model.MessageRole
import com.manihq.docmind.domain.repository.ConversationRepository
import com.manihq.docmind.domain.util.Clock
import com.manihq.docmind.domain.util.IdGenerator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

class RoomConversationRepository(
    private val db: DocMindDatabase,
    private val ids: IdGenerator,
    private val clock: Clock,
) : ConversationRepository {
    private val chat = db.chatDao()
    private val documents = db.documentDao()

    override fun observeConversations(documentId: String?, limit: Int): Flow<List<Conversation>> =
        chat.observeConversations(documentId, limit).map { rows ->
            rows.map { Conversation(it.conversation.id, it.conversation.documentId, it.conversation.title, it.conversation.createdAt, it.conversation.updatedAt, it.lastMessage?.take(160)) }
        }

    override fun observeMessages(conversationId: String): Flow<List<ChatMessage>> =
        combine(chat.observeMessages(conversationId), documents.observe("", null, false, "RECENT")) { rows, docs ->
            val names = docs.associate { it.id to it.name }
            rows.map { it.toDomain(names) }
        }

    override suspend fun getConversation(id: String): Conversation? =
        chat.getConversation(id)?.let { Conversation(it.id, it.documentId, it.title, it.createdAt, it.updatedAt) }

    override suspend fun getMessages(conversationId: String): List<ChatMessage> {
        val rows = chat.getMessages(conversationId)
        val names = documents.getByIds(rows.flatMap { r -> r.citations.map { it.documentId } }.distinct()).associate { it.id to it.name }
        return rows.map { it.toDomain(names) }
    }

    override suspend fun createConversation(documentId: String?, title: String): Conversation {
        val now = clock.now()
        val entity = ConversationEntity(ids.newId(), documentId, title.take(80), now, now)
        chat.insertConversation(entity)
        return Conversation(entity.id, documentId, entity.title, now, now)
    }

    override suspend fun saveMessage(message: ChatMessage) {
        db.withTransaction {
            chat.upsertMessage(ChatMessageEntity(message.id, message.conversationId, message.role.name, message.content, message.createdAt, message.evidence?.name, message.errorMessage, message.providerLabel))
            chat.deleteCitations(message.id)
            if (message.citations.isNotEmpty()) {
                chat.insertCitations(message.citations.map { CitationEntity(it.id, message.id, it.marker, it.documentId, it.pageNumber, it.chunkId, it.excerpt, it.score) })
            }
            val conversation = chat.getConversation(message.conversationId)
            if (conversation != null) {
                // The first question becomes the conversation title.
                val title = if (message.role == MessageRole.USER && conversation.title == NEW_TITLE) message.content.take(60) else conversation.title
                chat.touchConversation(conversation.id, title, clock.now())
            }
        }
    }

    override suspend fun deleteMessage(id: String) = chat.deleteMessage(id)
    override suspend fun deleteConversation(id: String) = chat.deleteConversation(id)
    override suspend fun deleteAll() = chat.deleteAllConversations()

    private fun MessageWithCitations.toDomain(names: Map<String, String>) = ChatMessage(
        id = message.id,
        conversationId = message.conversationId,
        role = enumOr(message.role, MessageRole.USER),
        content = message.content,
        createdAt = message.createdAt,
        citations = citations.sortedBy { it.marker }.map { Citation(it.id, it.messageId, it.marker, it.documentId, names[it.documentId] ?: "Document", it.pageNumber, it.chunkId, it.excerpt, it.score) },
        evidence = message.evidence?.let { enumOr(it, EvidenceLevel.PARTIAL) },
        errorMessage = message.errorMessage,
        providerLabel = message.providerLabel,
    )

    companion object {
        const val NEW_TITLE = "New conversation"
    }
}
