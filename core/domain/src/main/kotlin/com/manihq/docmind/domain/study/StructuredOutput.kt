package com.manihq.docmind.domain.study

import com.manihq.docmind.domain.ai.LlmClient
import com.manihq.docmind.domain.ai.LlmMessage
import com.manihq.docmind.domain.ai.LlmRequest
import com.manihq.docmind.domain.ai.LlmRole
import com.manihq.docmind.domain.model.Definition
import com.manihq.docmind.domain.model.Difficulty
import com.manihq.docmind.domain.model.SummarySections
import com.manihq.docmind.domain.util.DocError
import com.manihq.docmind.domain.util.Outcome
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable data class FlashcardDto(val question: String, val answer: String, val difficulty: String = "MEDIUM", val sourcePage: Int? = null)
@Serializable data class FlashcardsDto(val cards: List<FlashcardDto>)
@Serializable data class QuizQuestionDto(val question: String, val options: List<String>, val correctIndex: Int, val explanation: String = "", val sourcePage: Int? = null)
@Serializable data class QuizDto(val questions: List<QuizQuestionDto>)

/** Thrown by validators; the message is fed back to the model on retry. */
class OutputValidationException(message: String) : Exception(message)

object StudyJson {
    val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

    /** Models sometimes wrap JSON in Markdown fences or add prose; keep the outermost JSON object. */
    fun extractObject(raw: String): String? {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        return if (start >= 0 && end > start) raw.substring(start, end + 1) else null
    }
}

/**
 * Requests JSON, parses it, validates it, and retries once with the validation error when the output is malformed.
 * Never returns unvalidated model output.
 */
class StructuredGenerator(private val maxAttempts: Int = 2) {
    suspend fun <T, R> generate(client: LlmClient, request: LlmRequest, serializer: KSerializer<T>, validate: (T) -> R): Outcome<R> {
        var current = request.copy(jsonOutput = true)
        var lastProblem = "The response was not valid JSON."
        repeat(maxAttempts) {
            val raw = when (val r = client.complete(current)) {
                is Outcome.Failure -> return r
                is Outcome.Success -> r.value
            }
            val problem = try {
                val obj = StudyJson.extractObject(raw) ?: throw OutputValidationException("No JSON object found.")
                return Outcome.Success(validate(StudyJson.json.decodeFromString(serializer, obj)))
            } catch (e: OutputValidationException) {
                e.message ?: "Invalid output."
            } catch (e: IllegalArgumentException) {
                // SerializationException extends IllegalArgumentException.
                "The JSON did not match the schema."
            }
            lastProblem = problem
            current = current.copy(
                messages = current.messages + LlmMessage(LlmRole.MODEL, raw.take(4000)) +
                    LlmMessage(LlmRole.USER, "Your previous response was invalid: $problem Reply again with ONLY the corrected JSON object."),
            )
        }
        return Outcome.Failure(DocError.InvalidAiOutput("The AI response couldn't be validated ($lastProblem). Try again."))
    }
}

/** Validation rules for each structured output. Source pages are only kept if they were in the evidence. */
object StudyValidators {
    fun summary(s: SummarySections): SummarySections {
        val short = s.shortSummary.trim()
        if (short.isEmpty()) throw OutputValidationException("shortSummary must not be empty.")
        return SummarySections(
            shortSummary = short,
            keyPoints = s.keyPoints.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(15),
            definitions = s.definitions.filter { it.term.isNotBlank() && it.meaning.isNotBlank() }.map { Definition(it.term.trim(), it.meaning.trim()) }.distinctBy { it.term.lowercase() }.take(20),
            actionItems = s.actionItems.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(15),
            chapters = s.chapters.filter { it.title.isNotBlank() && it.summary.isNotBlank() }.take(20),
        )
    }

    data class ValidCard(val question: String, val answer: String, val difficulty: Difficulty, val sourcePage: Int?)

    fun flashcards(dto: FlashcardsDto, validPages: Set<Int>, max: Int): List<ValidCard> {
        val cards = dto.cards.mapNotNull { c ->
            val q = c.question.trim(); val a = c.answer.trim()
            if (q.isEmpty() || a.isEmpty()) null
            else ValidCard(q, a, difficultyOf(c.difficulty), c.sourcePage?.takeIf { it in validPages })
        }.distinctBy { it.question.lowercase() }.take(max)
        if (cards.isEmpty()) throw OutputValidationException("cards must contain at least one card with a question and an answer.")
        return cards
    }

    data class ValidQuestion(val question: String, val options: List<String>, val correctIndex: Int, val explanation: String, val sourcePage: Int?)

    fun quiz(dto: QuizDto, validPages: Set<Int>, max: Int): List<ValidQuestion> {
        val questions = dto.questions.mapNotNull { q ->
            val options = q.options.map { it.trim() }
            when {
                q.question.isBlank() -> null
                options.size !in 2..6 || options.any { it.isEmpty() } -> null
                options.map { it.lowercase() }.distinct().size != options.size -> null
                q.correctIndex !in options.indices -> null
                else -> ValidQuestion(q.question.trim(), options, q.correctIndex, q.explanation.trim(), q.sourcePage?.takeIf { it in validPages })
            }
        }.distinctBy { it.question.lowercase() }.take(max)
        if (questions.isEmpty()) throw OutputValidationException("questions must contain at least one question with 2-6 distinct options and a valid correctIndex.")
        return questions
    }

    fun difficultyOf(raw: String) = Difficulty.entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) } ?: Difficulty.MEDIUM
}
