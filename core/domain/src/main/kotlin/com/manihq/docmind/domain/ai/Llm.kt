package com.manihq.docmind.domain.ai

import com.manihq.docmind.domain.util.Outcome
import kotlinx.coroutines.flow.Flow

enum class LlmRole { USER, MODEL }

data class LlmMessage(val role: LlmRole, val text: String)

/** What the request is for. Real models only see the prompt; the offline mock uses this to produce its demo output. */
enum class LlmTask { RAG_ANSWER, SUMMARY, FLASHCARDS, QUIZ }

/** A numbered piece of retrieved evidence, as shown to the model and used for citation mapping. */
data class EvidenceBlock(val marker: Int, val documentId: String, val documentName: String, val pageNumber: Int, val chunkId: String, val text: String, val score: Float)

data class LlmRequest(
    val system: String,
    val messages: List<LlmMessage>,
    val task: LlmTask,
    val evidence: List<EvidenceBlock> = emptyList(),
    val temperature: Float = 0.2f,
    val maxOutputTokens: Int = 1024,
    /** Ask for a JSON response (structured generation). */
    val jsonOutput: Boolean = false,
)

/**
 * Transport to one AI provider (backend proxy, Gemini dev adapter, offline mock). Higher-level services —
 * [com.manihq.docmind.domain.rag.RagChatUseCase], summarisation and structured generation — are built on top, so no
 * class mixes every AI responsibility.
 */
interface LlmClient {
    val label: String
    val isRemote: Boolean
    /** Emits text deltas. Errors are thrown as DocException; cancellation stops the underlying request. */
    fun stream(request: LlmRequest): Flow<String>
    suspend fun complete(request: LlmRequest): Outcome<String>
}

/** Resolves the client for the user's current provider choice, enforcing configuration and consent. */
interface LlmProviders {
    suspend fun current(): Outcome<LlmClient>
}
