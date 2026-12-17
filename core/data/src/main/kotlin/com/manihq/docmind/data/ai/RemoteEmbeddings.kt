package com.manihq.docmind.data.ai

import com.manihq.docmind.data.network.AiConfig
import com.manihq.docmind.data.network.toDocError
import com.manihq.docmind.domain.model.AiProviderType
import com.manihq.docmind.domain.repository.SettingsRepository
import com.manihq.docmind.domain.util.Outcome
import com.manihq.docmind.domain.vector.EmbeddingProvider
import com.manihq.docmind.domain.vector.EmbeddingProviders
import com.manihq.docmind.domain.vector.EmbeddingTask
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException

// region Backend proxy (production)

@Serializable data class BackendEmbeddingRequest(val texts: List<String>, val task: String)
@Serializable data class BackendEmbeddingResponse(val model: String, val vectors: List<List<Float>>)
@Serializable data class BackendModelResponse(val model: String)

/** The backend's current embedding model, remembered across provider instances for one backend URL. */
class BackendModelCache {
    @Volatile var model: String? = null
}

/**
 * Calls `POST {backend}/v1/embeddings`; see docs/AI_BACKEND.md for the contract.
 *
 * Vectors are stored under `backend:<model>`, where `<model>` is what the backend reports (model and
 * dimensionality), so a model change on the server never mixes incompatible vectors.
 */
class BackendEmbeddingProvider(
    private val client: HttpClient,
    private val baseUrl: String,
    private val cache: BackendModelCache = BackendModelCache(),
) : EmbeddingProvider {
    override val modelId: String get() = cache.model?.let(::idFor) ?: UNKNOWN_MODEL_ID
    override val label = "Backend embeddings (Gemini)"
    override val maxBatchSize = 64
    override val isRemote = true

    override suspend fun embed(texts: List<String>, task: EmbeddingTask): Outcome<List<FloatArray>> = remoteCall {
        val response = client.post("${baseUrl.trimEnd('/')}/v1/embeddings") {
            contentType(ContentType.Application.Json)
            // Upper case, exactly as documented: "DOCUMENT" or "QUERY".
            setBody(BackendEmbeddingRequest(texts, task.name))
        }.body<BackendEmbeddingResponse>()
        cache.model = response.model
        response.vectors.map { it.toFloatArray() }
    }

    /** Asks `GET {backend}/v1/embeddings/model` once per backend; null when it can't be reached. */
    override suspend fun currentModelId(): String? {
        cache.model?.let { return idFor(it) }
        val model = remoteCall { client.get("${baseUrl.trimEnd('/')}/v1/embeddings/model").body<BackendModelResponse>().model }.getOrNull()
            ?: return null
        cache.model = model
        return idFor(model)
    }

    companion object {
        /** Before the backend has reported its model. Earlier versions stored every backend vector under this id. */
        const val UNKNOWN_MODEL_ID = "backend-embeddings"
        fun idFor(model: String) = "backend:$model"
    }
}

// endregion

// region Gemini direct (debug builds only)

@Serializable data class GeminiPart(val text: String)
@Serializable data class GeminiContent(val parts: List<GeminiPart>, val role: String? = null)
@Serializable data class GeminiEmbedRequest(val model: String, val content: GeminiContent, val taskType: String, val outputDimensionality: Int? = null)
@Serializable data class GeminiBatchEmbedRequest(val requests: List<GeminiEmbedRequest>)
@Serializable data class GeminiEmbedding(val values: List<Float>)
@Serializable data class GeminiBatchEmbedResponse(val embeddings: List<GeminiEmbedding>)

/**
 * Development-only adapter for the Gemini `batchEmbedContents` REST endpoint. The key comes from local.properties and
 * is compiled into debug builds only; release builds use the backend. Never ship a production key in an APK.
 */
class GeminiEmbeddingProvider(private val client: HttpClient, private val apiKey: String, private val model: String, private val dimensions: Int = 768) : EmbeddingProvider {
    override val modelId = "gemini:$model:$dimensions"
    override val label = "Gemini embeddings ($model, debug)"
    override val maxBatchSize = 100
    override val isRemote = true

    override suspend fun embed(texts: List<String>, task: EmbeddingTask): Outcome<List<FloatArray>> = remoteCall {
        val taskType = if (task == EmbeddingTask.QUERY) "RETRIEVAL_QUERY" else "RETRIEVAL_DOCUMENT"
        client.post("$GEMINI_BASE/models/$model:batchEmbedContents") {
            header("x-goog-api-key", apiKey)
            contentType(ContentType.Application.Json)
            setBody(GeminiBatchEmbedRequest(texts.map { GeminiEmbedRequest("models/$model", GeminiContent(listOf(GeminiPart(it))), taskType, dimensions) }))
        }.body<GeminiBatchEmbedResponse>().embeddings.map { it.values.toFloatArray() }
    }

    companion object {
        const val GEMINI_BASE = "https://generativelanguage.googleapis.com/v1beta"
    }
}

// endregion

internal suspend fun <T> remoteCall(block: suspend () -> T): Outcome<T> = try {
    Outcome.Success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Outcome.Failure(e.toDocError())
}

/** Picks the remote embedding model from settings: only when configured AND the user consented to remote AI. */
class SettingsEmbeddingProviders(
    override val local: EmbeddingProvider,
    private val settings: SettingsRepository,
    private val config: AiConfig,
    private val client: HttpClient,
) : EmbeddingProviders {
    private val backendModels = ConcurrentHashMap<String, BackendModelCache>()

    override suspend fun remote(): EmbeddingProvider? {
        val s = settings.settings.first()
        if (!s.remoteAiConsent) return null
        return when (s.aiProvider) {
            AiProviderType.BACKEND -> config.backendUrl.takeIf { it.isNotBlank() }?.let { url ->
                BackendEmbeddingProvider(client, url, backendModels.getOrPut(url) { BackendModelCache() })
            }
            AiProviderType.GEMINI_DEV -> config.geminiDevApiKey.takeIf { it.isNotBlank() }?.let { GeminiEmbeddingProvider(client, it, config.embeddingModel) }
            AiProviderType.MOCK -> null
        }
    }
}
