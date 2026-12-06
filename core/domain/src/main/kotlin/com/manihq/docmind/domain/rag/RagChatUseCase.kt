package com.manihq.docmind.domain.rag

import com.manihq.docmind.domain.ai.LlmMessage
import com.manihq.docmind.domain.ai.LlmProviders
import com.manihq.docmind.domain.ai.LlmRequest
import com.manihq.docmind.domain.ai.LlmRole
import com.manihq.docmind.domain.ai.LlmTask
import com.manihq.docmind.domain.model.ChatMessage
import com.manihq.docmind.domain.model.EvidenceLevel
import com.manihq.docmind.domain.model.MessageRole
import com.manihq.docmind.domain.repository.ConversationRepository
import com.manihq.docmind.domain.util.Clock
import com.manihq.docmind.domain.util.DocError
import com.manihq.docmind.domain.util.DocException
import com.manihq.docmind.domain.util.IdGenerator
import com.manihq.docmind.domain.util.Outcome
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException

/** Progress of one question through the RAG pipeline, for the UI. */
sealed interface ChatEvent {
    data object Retrieving : ChatEvent
    data class Generating(val evidence: EvidenceLevel, val sources: Int, val providerLabel: String) : ChatEvent
    data class Partial(val text: String) : ChatEvent
    data class Completed(val message: ChatMessage) : ChatEvent
    data class Failed(val error: DocError, val partial: ChatMessage?) : ChatEvent
}

/**
 * User question → validation → retrieval → evidence policy → context (token budget) → prompt → streaming generation
 * → citation mapping → persistence.
 *
 * If retrieval finds no sufficiently relevant evidence, the model is not called: the reply says the documents don't
 * contain enough information and suggests questions that the documents can answer.
 */
class RagChatUseCase(
    private val retriever: Retriever,
    private val contextBuilder: ContextBuilder,
    private val providers: LlmProviders,
    private val conversations: ConversationRepository,
    private val ids: IdGenerator,
    private val clock: Clock,
) {
    fun ask(conversationId: String, question: String, documentIds: Set<String>): Flow<ChatEvent> = flow {
        val q = when (val v = QueryValidator.validate(question)) {
            is Outcome.Failure -> { emit(ChatEvent.Failed(v.error, null)); return@flow }
            is Outcome.Success -> v.value
        }
        val history = conversations.getMessages(conversationId)
        conversations.saveMessage(ChatMessage(ids.newId(), conversationId, MessageRole.USER, q, clock.now()))
        emitAll(answer(conversationId, q, documentIds, history))
    }

    /** Re-answers the most recent user question, replacing the previous assistant reply (regenerate / retry). */
    fun regenerate(conversationId: String, documentIds: Set<String>): Flow<ChatEvent> = flow {
        val messages = conversations.getMessages(conversationId)
        val lastUser = messages.lastOrNull { it.role == MessageRole.USER } ?: return@flow
        messages.filter { it.role == MessageRole.ASSISTANT && it.createdAt >= lastUser.createdAt }.forEach { conversations.deleteMessage(it.id) }
        emitAll(answer(conversationId, lastUser.content, documentIds, messages.takeWhile { it.id != lastUser.id }))
    }

    private fun answer(conversationId: String, question: String, documentIds: Set<String>, history: List<ChatMessage>): Flow<ChatEvent> = flow {
        val messageId = ids.newId()
        val createdAt = clock.now()
        emit(ChatEvent.Retrieving)

        val retrieval = when (val r = retriever.retrieve(question, documentIds)) {
            is Outcome.Failure -> { emit(ChatEvent.Failed(r.error, null)); return@flow }
            is Outcome.Success -> r.value
        }
        val evidence = EvidencePolicy.assess(retrieval)
        if (evidence == EvidenceLevel.INSUFFICIENT) {
            val reply = ChatMessage(messageId, conversationId, MessageRole.ASSISTANT, insufficientReply(retrieval), createdAt, evidence = evidence, providerLabel = "DocMind retrieval")
            conversations.saveMessage(reply)
            emit(ChatEvent.Completed(reply))
            return@flow
        }

        val client = when (val c = providers.current()) {
            is Outcome.Failure -> { emit(ChatEvent.Failed(c.error, null)); return@flow }
            is Outcome.Success -> c.value
        }
        val context = contextBuilder.build(retrieval.chunks)
        val llmHistory = PromptBuilder.history(history.filter { it.errorMessage == null }.map {
            LlmMessage(if (it.role == MessageRole.USER) LlmRole.USER else LlmRole.MODEL, it.content)
        })
        val request = LlmRequest(
            system = PromptBuilder.SYSTEM_PROMPT,
            messages = PromptBuilder.messages(llmHistory, question, context, evidence),
            task = LlmTask.RAG_ANSWER,
            evidence = context.blocks,
        )
        emit(ChatEvent.Generating(evidence, context.blocks.size, client.label))

        val buffer = StringBuilder()
        fun snapshot(error: String?): ChatMessage {
            val mapped = CitationMapper.map(buffer.toString(), context.blocks, messageId)
            val level = if (mapped.claimedInsufficient) EvidenceLevel.INSUFFICIENT else evidence
            return ChatMessage(messageId, conversationId, MessageRole.ASSISTANT, mapped.text, createdAt, mapped.citations, level, error, client.label)
        }
        try {
            client.stream(request).collect { delta ->
                buffer.append(delta)
                emit(ChatEvent.Partial(buffer.toString()))
            }
            if (buffer.isBlank()) throw DocException(DocError.InvalidAiOutput("The AI returned an empty answer. Try again."))
            val message = snapshot(null)
            conversations.saveMessage(message)
            emit(ChatEvent.Completed(message))
        } catch (e: CancellationException) {
            // "Stop generating": keep what was produced so far, clearly marked as stopped.
            if (buffer.isNotBlank()) withContext(NonCancellable) { conversations.saveMessage(snapshot("Stopped")) }
            throw e
        } catch (e: DocException) {
            val partial = buffer.takeIf { it.isNotBlank() }?.let { snapshot(e.error.message) }?.also { conversations.saveMessage(it) }
            emit(ChatEvent.Failed(e.error, partial))
        }
    }

    private fun insufficientReply(retrieval: Retrieval): String = buildString {
        append("I couldn't find enough information in ")
        append(if (retrieval.chunks.map { it.documentId }.distinct().size == 1) "this document" else "your documents")
        append(" to answer that, so I won't guess.")
        val topics = retrieval.chunks.take(3).mapNotNull { firstSentence(it.text) }
        if (topics.isNotEmpty()) {
            append("\n\nThe closest passages talk about:\n")
            retrieval.chunks.take(3).forEach { chunk -> firstSentence(chunk.text)?.let { append("- ").append(it).append(" (page ${chunk.pageNumber})\n") } }
        }
        append("\nTry asking:\n- What is this document about?\n- What are the main concepts?")
    }

    private fun firstSentence(text: String) = text.split(Regex("(?<=[.!?])\\s+")).firstOrNull()?.trim()?.take(140)?.takeIf { it.length > 20 }
}
