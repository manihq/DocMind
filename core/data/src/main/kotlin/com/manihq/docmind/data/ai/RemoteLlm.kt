package com.manihq.docmind.data.ai

import com.manihq.docmind.data.network.AiConfig
import com.manihq.docmind.data.network.AiJson
import com.manihq.docmind.data.network.toDocError
import com.manihq.docmind.domain.ai.LlmClient
import com.manihq.docmind.domain.ai.LlmProviders
import com.manihq.docmind.domain.ai.LlmRequest
import com.manihq.docmind.domain.ai.LlmRole
import com.manihq.docmind.domain.ai.MockLlmClient
import com.manihq.docmind.domain.model.AiProviderType
import com.manihq.docmind.domain.repository.SettingsRepository
import com.manihq.docmind.domain.util.DocError
import com.manihq.docmind.domain.util.DocException
import com.manihq.docmind.domain.util.Outcome
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.preparePost
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.utils.io.readUTF8Line
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.Serializable
import kotlin.coroutines.cancellation.CancellationException

// region Backend proxy (production)

@Serializable data class BackendMessage(val role: String, val text: String)
@Serializable data class BackendChatRequest(val system: String, val messages: List<BackendMessage>, val temperature: Float, val maxOutputTokens: Int, val json: Boolean)
@Serializable data class BackendStreamEvent(val delta: String? = null, val done: Boolean = false, val error: String? = null)
@Serializable data class BackendChatResponse(val text: String)

/**
 * Talks to the DocMind backend (docs/AI_BACKEND.md). The backend holds the Gemini key, applies quotas and returns
 * newline-delimited JSON events for streaming. The app never sees the provider key.
 */
class BackendLlmClient(private val client: HttpClient, private val baseUrl: String) : LlmClient {
    override val label = "DocMind backend (Gemini)"
    override val isRemote = true

    private fun body(request: LlmRequest) = BackendChatRequest(
        request.system,
        request.messages.map { BackendMessage(if (it.role == LlmRole.USER) "user" else "model", it.text) },
        request.temperature,
        request.maxOutputTokens,
        request.jsonOutput,
    )

    override fun stream(request: LlmRequest): Flow<String> = flow {
        try {
            client.preparePost("${baseUrl.trimEnd('/')}/v1/chat/stream") {
                contentType(ContentType.Application.Json)
                setBody(body(request))
            }.execute { response ->
                val channel = response.bodyAsChannel()
                while (true) {
                    val line = channel.readUTF8Line() ?: break
                    if (line.isBlank()) continue
                    val event = AiJson.decodeFromString(BackendStreamEvent.serializer(), line)
                    event.error?.let { throw DocException(DocError.Ai("The AI service reported an error.")) }
                    event.delta?.let { emit(it) }
                    if (event.done) break
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: DocException) {
            throw e
        } catch (e: Exception) {
            throw DocException(e.toDocError())
        }
    }

    override suspend fun complete(request: LlmRequest): Outcome<String> = remoteCall {
        client.post("${baseUrl.trimEnd('/')}/v1/chat") {
            contentType(ContentType.Application.Json)
            setBody(body(request))
        }.body<BackendChatResponse>().text
    }
}

// endregion

// region Gemini direct (debug builds only)

@Serializable data class GeminiGenerationConfig(val temperature: Float, val maxOutputTokens: Int, val responseMimeType: String? = null)
@Serializable data class GeminiGenerateRequest(val contents: List<GeminiContent>, val systemInstruction: GeminiContent, val generationConfig: GeminiGenerationConfig)
@Serializable data class GeminiCandidate(val content: GeminiContent? = null, val finishReason: String? = null)
@Serializable data class GeminiGenerateResponse(val candidates: List<GeminiCandidate> = emptyList())

/**
 * Development-only Gemini adapter (`generateContent` / `streamGenerateContent?alt=sse`). For local experiments with a
 * personal key from local.properties; compiled out of release builds, which must use the backend.
 */
class GeminiDevLlmClient(private val client: HttpClient, private val apiKey: String, private val model: String) : LlmClient {
    override val label = "Gemini $model (debug)"
    override val isRemote = true

    private fun body(request: LlmRequest) = GeminiGenerateRequest(
        contents = request.messages.map { GeminiContent(listOf(GeminiPart(it.text)), if (it.role == LlmRole.USER) "user" else "model") },
        systemInstruction = GeminiContent(listOf(GeminiPart(request.system))),
        generationConfig = GeminiGenerationConfig(request.temperature, request.maxOutputTokens, if (request.jsonOutput) "application/json" else null),
    )

    private fun GeminiGenerateResponse.text() = candidates.firstOrNull()?.content?.parts?.joinToString("") { it.text }.orEmpty()

    override fun stream(request: LlmRequest): Flow<String> = flow {
        try {
            client.preparePost("${GeminiEmbeddingProvider.GEMINI_BASE}/models/$model:streamGenerateContent?alt=sse") {
                header("x-goog-api-key", apiKey)
                contentType(ContentType.Application.Json)
                setBody(body(request))
            }.execute { response ->
                val channel = response.bodyAsChannel()
                while (true) {
                    val line = channel.readUTF8Line() ?: break
                    if (!line.startsWith("data:")) continue
                    val text = AiJson.decodeFromString(GeminiGenerateResponse.serializer(), line.removePrefix("data:").trim()).text()
                    if (text.isNotEmpty()) emit(text)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: DocException) {
            throw e
        } catch (e: Exception) {
            throw DocException(e.toDocError())
        }
    }

    override suspend fun complete(request: LlmRequest): Outcome<String> = remoteCall {
        client.post("${GeminiEmbeddingProvider.GEMINI_BASE}/models/$model:generateContent") {
            header("x-goog-api-key", apiKey)
            contentType(ContentType.Application.Json)
            setBody(body(request))
        }.body<GeminiGenerateResponse>().text()
    }
}

// endregion

/**
 * Resolves the user's provider. Remote providers require configuration AND explicit consent, because document
 * excerpts are sent to them. The mock needs neither and is always available.
 */
class SettingsLlmProviders(
    private val settings: SettingsRepository,
    private val config: AiConfig,
    private val client: HttpClient,
    private val mock: MockLlmClient = MockLlmClient(),
) : LlmProviders {
    override suspend fun current(): Outcome<LlmClient> {
        val s = settings.settings.first()
        return when (s.aiProvider) {
            AiProviderType.MOCK -> Outcome.Success(mock)
            AiProviderType.BACKEND -> when {
                config.backendUrl.isBlank() -> Outcome.Failure(DocError.NotConfigured("No AI backend is configured. Set DOCMIND_BACKEND_URL (see docs/AI_BACKEND.md) or use the offline demo."))
                !s.remoteAiConsent -> Outcome.Failure(DocError.ConsentRequired())
                else -> Outcome.Success(BackendLlmClient(client, config.backendUrl))
            }
            AiProviderType.GEMINI_DEV -> when {
                config.geminiDevApiKey.isBlank() -> Outcome.Failure(DocError.NotConfigured("Gemini direct access is only for debug builds with GEMINI_DEV_API_KEY in local.properties."))
                !s.remoteAiConsent -> Outcome.Failure(DocError.ConsentRequired())
                else -> Outcome.Success(GeminiDevLlmClient(client, config.geminiDevApiKey, config.chatModel))
            }
        }
    }
}
