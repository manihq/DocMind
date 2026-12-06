package com.manihq.docmind.domain.repository

import com.manihq.docmind.domain.model.ChatMessage
import com.manihq.docmind.domain.model.Conversation
import kotlinx.coroutines.flow.Flow

interface ConversationRepository {
    /** [documentId] null = conversations across all documents too. */
    fun observeConversations(documentId: String? = null, limit: Int = 50): Flow<List<Conversation>>
    fun observeMessages(conversationId: String): Flow<List<ChatMessage>>
    suspend fun getConversation(id: String): Conversation?
    suspend fun getMessages(conversationId: String): List<ChatMessage>
    suspend fun createConversation(documentId: String?, title: String): Conversation
    /** Inserts or replaces a message and its citations atomically, and bumps the conversation's updatedAt/title. */
    suspend fun saveMessage(message: ChatMessage)
    suspend fun deleteMessage(id: String)
    suspend fun deleteConversation(id: String)
    suspend fun deleteAll()
}
