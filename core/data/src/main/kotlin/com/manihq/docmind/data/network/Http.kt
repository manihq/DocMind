package com.manihq.docmind.data.network

import com.manihq.docmind.domain.util.DocError
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.ResponseException
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.ContentConvertException
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.IOException

/**
 * AI configuration supplied by the app module from BuildConfig (local.properties). The production path is
 * [backendUrl]: a server you control that holds the Gemini key. [geminiDevApiKey] is only set in debug builds.
 */
data class AiConfig(val backendUrl: String, val geminiDevApiKey: String, val chatModel: String = "gemini-2.0-flash", val embeddingModel: String = "gemini-embedding-001")

val AiJson = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }

fun createHttpClient(engine: HttpClientEngine = OkHttp.create()): HttpClient = HttpClient(engine) {
    expectSuccess = true
    install(ContentNegotiation) { json(AiJson) }
    install(HttpTimeout) {
        connectTimeoutMillis = 15_000
        requestTimeoutMillis = 120_000
        socketTimeoutMillis = 60_000
    }
}

/** Maps transport exceptions to user-safe errors. Response bodies are never included (they may echo document text). */
fun Throwable.toDocError(): DocError = when (this) {
    is HttpRequestTimeoutException -> DocError.Network("The AI service timed out. Try again.", this)
    is ResponseException -> when (response.status.value) {
        401, 403 -> DocError.Ai("The AI service rejected the request. Check the provider configuration.", this)
        429 -> DocError.Ai("The AI service is busy (rate limited). Try again shortly.", this)
        in 500..599 -> DocError.Ai("The AI service is having problems. Try again later.", this)
        else -> DocError.Ai("The AI request failed (${response.status.value}).", this)
    }
    is SerializationException, is ContentConvertException -> DocError.InvalidAiOutput()
    is IOException -> DocError.Network(cause = this)
    else -> DocError.Ai(cause = this)
}
