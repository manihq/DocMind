package com.manihq.docmind.data.repository

import androidx.room.withTransaction
import com.manihq.docmind.data.db.DocMindDatabase
import com.manihq.docmind.data.db.FlashcardEntity
import com.manihq.docmind.data.db.QuizEntity
import com.manihq.docmind.data.db.QuizQuestionEntity
import com.manihq.docmind.data.db.SummaryEntity
import com.manihq.docmind.data.db.enumOr
import com.manihq.docmind.domain.model.Difficulty
import com.manihq.docmind.domain.model.Flashcard
import com.manihq.docmind.domain.model.FlashcardStatus
import com.manihq.docmind.domain.model.Quiz
import com.manihq.docmind.domain.model.QuizQuestion
import com.manihq.docmind.domain.model.Summary
import com.manihq.docmind.domain.model.SummaryType
import com.manihq.docmind.domain.repository.StudyRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

class RoomStudyRepository(private val db: DocMindDatabase) : StudyRepository {
    private val dao = db.studyDao()
    private val options = ListSerializer(String.serializer())

    override fun observeSummaries(documentId: String): Flow<List<Summary>> = dao.observeSummaries(documentId).map { rows ->
        rows.map { Summary(it.id, it.documentId, enumOr(it.type, SummaryType.SHORT), it.content, it.createdAt, it.providerLabel) }
    }

    /** One summary per (document, type): regenerating replaces the previous one. */
    override suspend fun saveSummary(summary: Summary) {
        db.withTransaction {
            val existing = dao.getSummary(summary.documentId, summary.type.name)
            dao.upsertSummary(SummaryEntity(existing?.id ?: summary.id, summary.documentId, summary.content, summary.type.name, summary.createdAt, summary.providerLabel))
        }
    }

    override fun observeFlashcards(documentId: String): Flow<List<Flashcard>> = dao.observeFlashcards(documentId).map { rows ->
        rows.map { Flashcard(it.id, it.documentId, it.question, it.answer, enumOr(it.difficulty, Difficulty.MEDIUM), it.sourcePage, enumOr(it.status, FlashcardStatus.NEW)) }
    }

    override suspend fun replaceFlashcards(documentId: String, cards: List<Flashcard>) {
        db.withTransaction {
            dao.deleteFlashcards(documentId)
            dao.insertFlashcards(cards.mapIndexed { i, c -> FlashcardEntity(c.id, documentId, c.question, c.answer, c.difficulty.name, c.sourcePage, c.status.name, i) })
        }
    }

    override suspend fun setFlashcardStatus(id: String, status: FlashcardStatus) = dao.setFlashcardStatus(id, status.name)

    override fun observeQuizzes(documentId: String): Flow<List<Quiz>> = dao.observeQuizzes(documentId).map { rows ->
        rows.map { Quiz(it.id, it.documentId, it.title, enumOr(it.difficulty, Difficulty.MEDIUM), it.createdAt, emptyList()) }
    }

    override suspend fun getQuiz(id: String): Quiz? {
        val quiz = dao.getQuiz(id) ?: return null
        val questions = dao.getQuizQuestions(id).map {
            QuizQuestion(it.id, it.quizId, it.question, Json.decodeFromString(options, it.options), it.correctAnswer, it.explanation, it.sourcePage)
        }
        return Quiz(quiz.id, quiz.documentId, quiz.title, enumOr(quiz.difficulty, Difficulty.MEDIUM), quiz.createdAt, questions)
    }

    override suspend fun saveQuiz(quiz: Quiz) {
        db.withTransaction {
            dao.insertQuiz(QuizEntity(quiz.id, quiz.documentId, quiz.title, quiz.difficulty.name, quiz.createdAt))
            dao.insertQuizQuestions(quiz.questions.mapIndexed { i, q ->
                QuizQuestionEntity(q.id, quiz.id, q.question, Json.encodeToString(options, q.options), q.correctIndex, q.explanation, q.sourcePage, i)
            })
        }
    }
}
