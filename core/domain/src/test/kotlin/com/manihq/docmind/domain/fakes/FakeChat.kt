package com.manihq.docmind.domain.fakes

import com.manihq.docmind.domain.ai.LlmClient
import com.manihq.docmind.domain.ai.LlmProviders
import com.manihq.docmind.domain.ai.LlmRequest
import com.manihq.docmind.domain.model.ChatMessage
import com.manihq.docmind.domain.model.Conversation
import com.manihq.docmind.domain.repository.ConversationRepository
import com.manihq.docmind.domain.util.DocError
import com.manihq.docmind.domain.util.DocException
import com.manihq.docmind.domain.util.Outcome
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

class FakeConversationRepository : ConversationRepository {
    val messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    private val conversations = mutableMapOf<String, Conversation>()

    override fun observeConversations(documentId: String?, limit: Int): Flow<List<Conversation>> = MutableStateFlow(conversations.values.toList())
    override fun observeMessages(conversationId: String) = messages.map { list -> list.filter { it.conversationId == conversationId } }
    override suspend fun getConversation(id: String) = conversations[id]
    override suspend fun getMessages(conversationId: String) = messages.value.filter { it.conversationId == conversationId }.sortedBy { it.createdAt }
    override suspend fun createConversation(documentId: String?, title: String) = Conversation("conv-${conversations.size}", documentId, title, 0, 0).also { conversations[it.id] = it }
    override suspend fun saveMessage(message: ChatMessage) { messages.value = messages.value.filterNot { it.id == message.id } + message }
    override suspend fun deleteMessage(id: String) { messages.value = messages.value.filterNot { it.id == id } }
    override suspend fun deleteConversation(id: String) { conversations -= id; messages.value = messages.value.filterNot { it.conversationId == id } }
    override suspend fun deleteAll() { conversations.clear(); messages.value = emptyList() }
}

/** Scripted LLM: streams [chunks], optionally fails after them or hangs forever (to test cancellation). */
class ScriptedLlm(var chunks: List<String> = listOf("Answer"), var failAfter: DocError? = null, var hang: Boolean = false) : LlmClient {
    override val label = "Scripted"
    override val isRemote = false
    val requests = mutableListOf<LlmRequest>()
    override fun stream(request: LlmRequest): Flow<String> = flow {
        requests += request
        chunks.forEach { emit(it) }
        failAfter?.let { throw DocException(it) }
        if (hang) awaitCancellation()
    }
    override suspend fun complete(request: LlmRequest): Outcome<String> { requests += request; return Outcome.Success(chunks.joinToString("")) }
}

class FakeLlmProviders(var result: Outcome<LlmClient>) : LlmProviders {
    override suspend fun current() = result
}
