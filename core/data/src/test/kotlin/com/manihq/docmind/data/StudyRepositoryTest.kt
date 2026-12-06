package com.manihq.docmind.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manihq.docmind.data.repository.RoomDocumentRepository
import com.manihq.docmind.data.repository.RoomStudyRepository
import com.manihq.docmind.data.storage.FileStorage
import com.manihq.docmind.domain.model.Difficulty
import com.manihq.docmind.domain.model.Flashcard
import com.manihq.docmind.domain.model.FlashcardStatus
import com.manihq.docmind.domain.model.Quiz
import com.manihq.docmind.domain.model.QuizQuestion
import com.manihq.docmind.domain.model.Summary
import com.manihq.docmind.domain.model.SummaryType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(AndroidJUnit4::class)
class StudyRepositoryTest {
    @Test
    fun summariesFlashcardsAndQuizzesRoundTrip() = runTest {
        val db = inMemoryDb()
        val docs = RoomDocumentRepository(db, FileStorage(context()), FakeClock())
        docs.insert(document("d"))
        val repo = RoomStudyRepository(db)

        repo.saveSummary(Summary("s1", "d", SummaryType.SHORT, "{\"shortSummary\":\"one\"}", 1, "Mock"))
        repo.saveSummary(Summary("s2", "d", SummaryType.SHORT, "{\"shortSummary\":\"two\"}", 2, "Mock"))
        repo.saveSummary(Summary("s3", "d", SummaryType.DETAILED, "{\"shortSummary\":\"long\"}", 3, "Mock"))
        val summaries = repo.observeSummaries("d").first()
        assertEquals(2, summaries.size, "one summary per type")
        assertTrue(summaries.first { it.type == SummaryType.SHORT }.content.contains("two"))

        repo.replaceFlashcards("d", listOf(Flashcard("f1", "d", "Q1", "A1", Difficulty.EASY, 1, FlashcardStatus.NEW), Flashcard("f2", "d", "Q2", "A2", Difficulty.HARD, null, FlashcardStatus.NEW)))
        repo.setFlashcardStatus("f2", FlashcardStatus.KNOWN)
        assertEquals(listOf(FlashcardStatus.NEW, FlashcardStatus.KNOWN), repo.observeFlashcards("d").first().map { it.status })
        repo.replaceFlashcards("d", listOf(Flashcard("f3", "d", "Q3", "A3", Difficulty.MEDIUM, 2, FlashcardStatus.NEW)))
        assertEquals(listOf("Q3"), repo.observeFlashcards("d").first().map { it.question })

        repo.saveQuiz(Quiz("q", "d", "Quiz", Difficulty.MEDIUM, 5, listOf(QuizQuestion("qq1", "q", "Which?", listOf("a, with comma", "b"), 0, "why", 3))))
        val quiz = repo.getQuiz("q")!!
        assertEquals(listOf("a, with comma", "b"), quiz.questions.single().options)
        assertEquals(1, repo.observeQuizzes("d").first().size)

        docs.delete("d")
        assertTrue(repo.observeFlashcards("d").first().isEmpty(), "cascade delete")
        db.close()
    }
}
