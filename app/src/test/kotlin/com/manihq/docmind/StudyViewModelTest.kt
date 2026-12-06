package com.manihq.docmind

import androidx.lifecycle.SavedStateHandle
import com.manihq.docmind.domain.model.AppSettings
import com.manihq.docmind.domain.model.Difficulty
import com.manihq.docmind.domain.model.Quiz
import com.manihq.docmind.domain.model.QuizQuestion
import com.manihq.docmind.domain.repository.DocumentRepository
import com.manihq.docmind.domain.repository.SettingsRepository
import com.manihq.docmind.domain.repository.StudyRepository
import com.manihq.docmind.domain.study.Generated
import com.manihq.docmind.domain.study.StudyGenerator
import com.manihq.docmind.domain.util.DocError
import com.manihq.docmind.domain.util.Outcome
import com.manihq.docmind.feature.study.QuizViewModel
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class StudyViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val quiz = Quiz("q", "d", "Quiz", Difficulty.MEDIUM, 0, listOf(
        QuizQuestion("1", "q", "One?", listOf("a", "b"), 0, "", 1),
        QuizQuestion("2", "q", "Two?", listOf("a", "b"), 1, "", 2),
    ))
    private val generator = mockk<StudyGenerator>()
    private val documents = mockk<DocumentRepository> { every { observeDocument("d") } returns flowOf(doc("d")) }
    private val settings = mockk<SettingsRepository>(relaxed = true) { every { settings } returns flowOf(AppSettings()) }
    private val study = mockk<StudyRepository> { every { observeQuizzes("d") } returns flowOf(emptyList()) }

    private fun vm() = QuizViewModel(SavedStateHandle(mapOf("documentId" to "d", "tool" to "QUIZ")), documents, settings, study, generator)

    @Test
    fun quizSessionScoresAnswersAndLocksEachQuestion() = runTest {
        coEvery { generator.quiz("d", 2, Difficulty.HARD) } returns Outcome.Success(Generated(quiz, "Mock", partialCoverage = true))
        val vm = vm()
        vm.generate(2, Difficulty.HARD)
        advanceUntilIdle()
        assertTrue(vm.notice.value!!.contains("sampled"))

        vm.answer(0)
        vm.answer(1) // ignored: already answered
        vm.next()
        vm.answer(0) // wrong
        vm.next()
        val session = vm.session.value
        assertTrue(session.finished)
        assertEquals(1, session.result!!.correct)
        assertEquals(50, session.result!!.percent)

        vm.retake()
        assertFalse(vm.session.value.finished)
        assertTrue(vm.session.value.answers.isEmpty())
    }

    @Test
    fun generationErrorsAreExposed() = runTest {
        coEvery { generator.quiz(any(), any(), any()) } returns Outcome.Failure(DocError.InvalidAiOutput())
        val vm = vm()
        vm.generate(5, Difficulty.EASY)
        advanceUntilIdle()
        assertIs<DocError.InvalidAiOutput>(vm.error.value)
        assertFalse(vm.generating.value)
    }
}
