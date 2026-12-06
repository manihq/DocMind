package com.manihq.docmind.domain.ai

import com.manihq.docmind.domain.util.Outcome
import com.manihq.docmind.domain.vector.HashingEmbeddingProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * Offline demo provider. It is NOT a language model: it builds extractive output from the retrieved evidence
 * (sentences that share the most terms with the question, with real citation markers), so the whole pipeline —
 * retrieval, prompting, streaming, citation mapping, JSON validation — can be exercised without a network or API key.
 * The UI labels its output as "Offline demo (mock AI)".
 */
class MockLlmClient(private val tokenDelayMillis: Long = 12) : LlmClient {
    override val label = "Offline demo (mock AI)"
    override val isRemote = false

    override fun stream(request: LlmRequest): Flow<String> = flow {
        val text = respond(request)
        for (piece in Regex("""\S+\s*""").findAll(text).map { it.value }) {
            emit(piece)
            if (tokenDelayMillis > 0) delay(tokenDelayMillis)
        }
    }

    override suspend fun complete(request: LlmRequest): Outcome<String> = Outcome.Success(respond(request))

    private fun respond(request: LlmRequest): String = when (request.task) {
        LlmTask.RAG_ANSWER -> answer(request)
        LlmTask.SUMMARY -> summary(request.evidence)
        LlmTask.FLASHCARDS -> flashcards(request.evidence)
        LlmTask.QUIZ -> quiz(request.evidence)
    }

    private fun sentences(block: EvidenceBlock) = block.text.split(Regex("(?<=[.!?])\\s+")).map { it.trim() }.filter { it.length > 25 }

    private fun answer(request: LlmRequest): String {
        val question = request.messages.lastOrNull()?.text?.substringAfterLast("Question:")?.trim().orEmpty()
        val terms = HashingEmbeddingProvider.tokenize(question).toSet()
        val ranked = request.evidence.flatMap { block -> sentences(block).map { block to it } }
            .map { (block, s) -> Triple(block, s, HashingEmbeddingProvider.tokenize(s).count { it in terms }) }
            .filter { it.third > 0 }
            .sortedByDescending { it.third }
            .take(3)
        if (ranked.isEmpty()) return "NOT_ENOUGH_INFORMATION\nThe retrieved passages don't mention this directly."
        return buildString {
            appendLine("Here is what your documents say (extractive offline demo):")
            appendLine()
            ranked.forEach { (block, sentence, _) -> appendLine("- $sentence [${block.marker}]") }
        }.trim()
    }

    private fun summary(evidence: List<EvidenceBlock>): String {
        val all = evidence.flatMap { sentences(it).map { s -> it to s } }
        val obj = buildJsonObject {
            put("shortSummary", all.take(2).joinToString(" ") { it.second }.ifBlank { "The document is short." })
            putJsonArray("keyPoints") { all.take(5).forEach { add(JsonPrimitive(it.second)) } }
            putJsonArray("definitions") {
                all.mapNotNull { (_, s) -> Regex("""^([A-Z][\w\s-]{2,40}?) (?:is|are|means|refers to) (.+)$""").find(s) }.take(3).forEach {
                    add(buildJsonObject { put("term", it.groupValues[1].trim()); put("meaning", it.groupValues[2].trim()) })
                }
            }
            putJsonArray("actionItems") { all.filter { (_, s) -> Regex("""\b(must|should|need to|required)\b""", RegexOption.IGNORE_CASE).containsMatchIn(s) }.take(3).forEach { add(JsonPrimitive(it.second)) } }
            putJsonArray("chapters") {
                evidence.groupBy { it.pageNumber }.entries.take(4).forEach { (page, blocks) ->
                    add(buildJsonObject { put("title", "Page $page"); put("summary", sentences(blocks.first()).firstOrNull() ?: blocks.first().text.take(160)); put("pages", "$page") })
                }
            }
        }
        return Json.encodeToString(JsonObject.serializer(), obj)
    }

    private fun flashcards(evidence: List<EvidenceBlock>): String {
        val cards = evidence.flatMap { block -> sentences(block).map { block to it } }.take(8).map { (block, s) ->
            val words = s.split(' ')
            buildJsonObject {
                put("question", "Complete the statement: " + words.take((words.size * 0.6).toInt().coerceAtLeast(3)).joinToString(" ") + " …")
                put("answer", s)
                put("difficulty", if (s.length > 140) "HARD" else if (s.length > 80) "MEDIUM" else "EASY")
                put("sourcePage", block.pageNumber)
            }
        }
        return Json.encodeToString(JsonObject.serializer(), buildJsonObject { put("cards", JsonArray(cards)) })
    }

    private fun quiz(evidence: List<EvidenceBlock>): String {
        val facts = evidence.flatMap { block -> sentences(block).map { block to it } }.take(10)
        val questions = facts.mapIndexed { i, (block, s) ->
            val distractors = facts.filterIndexed { j, _ -> j != i }.map { it.second }.take(3)
            val options = (listOf(s) + distractors).take(4)
            val shift = i % options.size
            val rotated = options.drop(shift) + options.take(shift)
            buildJsonObject {
                put("question", "${i + 1}. Which statement appears in the document (page ${block.pageNumber})?")
                put("options", buildJsonArray { rotated.forEach { add(JsonPrimitive(it)) } })
                put("correctIndex", rotated.indexOf(s))
                put("explanation", "This sentence is taken from page ${block.pageNumber}.")
                put("sourcePage", block.pageNumber)
            }
        }.filter { (it["options"] as JsonArray).size >= 2 }
        return Json.encodeToString(JsonObject.serializer(), buildJsonObject { put("questions", JsonArray(questions)) })
    }
}
