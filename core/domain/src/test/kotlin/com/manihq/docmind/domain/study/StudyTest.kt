package com.manihq.docmind.domain.study

import com.manihq.docmind.domain.ai.LlmRequest
import com.manihq.docmind.domain.ai.LlmTask
import com.manihq.docmind.domain.ai.MockLlmClient
import com.manihq.docmind.domain.fakes.FakeDocumentRepository
import com.manihq.docmind.domain.fakes.FakeLlmProviders
import com.manihq.docmind.domain.fakes.ScriptedLlm
import com.manihq.docmind.domain.fakes.testDocument
import com.manihq.docmind.domain.model.Difficulty
import com.manihq.docmind.domain.model.DocumentChunk
import com.manihq.docmind.domain.model.DocumentStatus
import com.manihq.docmind.domain.model.Flashcard
import com.manihq.docmind.domain.model.FlashcardStatus
import com.manihq.docmind.domain.model.Quiz
import com.manihq.docmind.domain.model.Summary
import com.manihq.docmind.domain.model.SummarySections
import com.manihq.docmind.domain.model.SummaryType
import com.manihq.docmind.domain.repository.StudyRepository
import com.manihq.docmind.domain.util.DocError
import com.manihq.docmind.domain.util.Outcome
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class FakeStudyRepository : StudyRepository {
    val summaries = mutableListOf<Summary>()
    var cards = emptyList<Flashcard>()
    val quizzes = mutableListOf<Quiz>()
    override fun observeSummaries(documentId: String): Flow<List<Summary>> = MutableStateFlow(summaries.toList())
    override suspend fun saveSummary(summary: Summary) { summaries += summary }
    override fun observeFlashcards(documentId: String): Flow<List<Flashcard>> = MutableStateFlow(cards)
    override suspend fun replaceFlashcards(documentId: String, cards: List<Flashcard>) { this.cards = cards }
    override suspend fun setFlashcardStatus(id: String, status: FlashcardStatus) {}
    override fun observeQuizzes(documentId: String): Flow<List<Quiz>> = MutableStateFlow(quizzes.toList())
    override suspend fun getQuiz(id: String) = quizzes.firstOrNull { it.id == id }
    override suspend fun saveQuiz(quiz: Quiz) { quizzes += quiz }
}

class StudyTest {
    private val request = LlmRequest("s", emptyList(), LlmTask.FLASHCARDS)

    @Test
    fun structuredGeneratorExtractsJsonFromFencesAndRetriesInvalidOutput() = runTest {
        val llm = ScriptedLlm(listOf("not json at all"))
        var attempt = 0
        val client = object : com.manihq.docmind.domain.ai.LlmClient by llm {
            override suspend fun complete(request: LlmRequest): Outcome<String> {
                llm.requests += request
                return Outcome.Success(if (attempt++ == 0) "Sure! {\"cards\": []}" else "```json\n{\"cards\":[{\"question\":\"Q?\",\"answer\":\"A\",\"difficulty\":\"easy\",\"sourcePage\":99}]}\n```")
            }
        }
        val result = StructuredGenerator().generate(client, request, FlashcardsDto.serializer()) { StudyValidators.flashcards(it, setOf(1, 2), 10) }
        val cards = result.getOrNull()!!
        assertEquals(Difficulty.EASY, cards.single().difficulty)
        assertNull(cards.single().sourcePage, "page 99 was not in the evidence")
        assertTrue(llm.requests.last().messages.last().text.contains("previous response was invalid"))
        assertTrue(llm.requests.all { it.jsonOutput })
    }

    @Test
    fun structuredGeneratorGivesUpAfterMaxAttempts() = runTest {
        val result = StructuredGenerator(maxAttempts = 2).generate(ScriptedLlm(listOf("{\"oops\": 1}")), request, QuizDto.serializer()) { it }
        assertIs<DocError.InvalidAiOutput>(result.errorOrNull())
    }

    @Test
    fun quizValidatorRejectsBrokenQuestions() {
        val dto = QuizDto(listOf(
            QuizQuestionDto("Good?", listOf("a", "b", "c"), 1, "because", 2),
            QuizQuestionDto("Out of range?", listOf("a", "b"), 5),
            QuizQuestionDto("Duplicates?", listOf("x", "X"), 0),
            QuizQuestionDto("", listOf("a", "b"), 0),
            QuizQuestionDto("One option?", listOf("a"), 0),
        ))
        val valid = StudyValidators.quiz(dto, setOf(2), 10)
        assertEquals(listOf("Good?"), valid.map { it.question })
        assertEquals(2, valid.single().sourcePage)
        assertFailsWith<OutputValidationException> { StudyValidators.quiz(QuizDto(dto.questions.drop(1)), emptySet(), 10) }
        assertFailsWith<OutputValidationException> { StudyValidators.summary(SummarySections("  ")) }
    }

    @Test
    fun sourceSelectorSamplesLargeDocumentsEvenly() {
        val chunks = (0 until 100).map { DocumentChunk("c$it", "d", it / 10 + 1, it, "x".repeat(1000), 0, 1000) }
        val source = StudySourceSelector.select("Doc", chunks, tokenBudget = 5000)
        assertTrue(source.isPartial)
        assertTrue(source.text.length <= 5000 * 4 + 400)
        val pages = source.blocks.map { it.pageNumber }
        assertEquals(1, pages.first())
        assertTrue(pages.last() >= 9, "sampled through the end of the document: $pages")
        val small = StudySourceSelector.select("Doc", chunks.take(3))
        assertEquals(3, small.blocks.size)
        assertTrue(!small.isPartial)
    }

    @Test
    fun generatorProducesValidatedMaterialWithTheMockProvider() = runTest {
        val docs = FakeDocumentRepository()
        docs.put(testDocument("d", name = "Policy"))
        val texts = listOf(
            "Employees must submit expense reports within 30 days of purchase.",
            "Annual leave is 20 days and should be approved by a manager in advance.",
            "Remote work requires a secure connection and must follow the security policy.",
            "Training is mandatory for all new staff during the first month of employment.",
        )
        docs.saveChunks("d", texts.mapIndexed { i, t -> DocumentChunk("d-c$i", "d", i + 1, i, t, 0, t.length) })
        val study = FakeStudyRepository()
        var n = 0
        val generator = StudyGenerator(docs, study, FakeLlmProviders(Outcome.Success(MockLlmClient(0))), { "id${n++}" }, { 1L })

        val summary = generator.summary("d", SummaryType.STRUCTURED).getOrNull()!!
        assertEquals("Offline demo (mock AI)", summary.providerLabel)
        assertTrue(study.summaries.single().content.contains("shortSummary"))

        val cards = generator.flashcards("d", 3).getOrNull()!!.value
        assertEquals(3, cards.size)
        assertTrue(cards.all { it.sourcePage in 1..4 })

        val quiz = generator.quiz("d", 4).getOrNull()!!.value
        assertEquals(4, quiz.questions.size)
        assertTrue(quiz.questions.all { it.correctIndex in it.options.indices })
        assertEquals(4, QuizResult.of(quiz, quiz.questions.associate { it.id to it.correctIndex }).correct)

        docs.put(testDocument("p", status = DocumentStatus.EXTRACTING))
        assertIs<DocError.Validation>(generator.quiz("p").errorOrNull())
    }
}
