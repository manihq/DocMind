package com.manihq.docmind.domain.repository

import com.manihq.docmind.domain.model.Flashcard
import com.manihq.docmind.domain.model.FlashcardStatus
import com.manihq.docmind.domain.model.Quiz
import com.manihq.docmind.domain.model.Summary
import com.manihq.docmind.domain.model.SummaryType
import kotlinx.coroutines.flow.Flow

interface StudyRepository {
    fun observeSummaries(documentId: String): Flow<List<Summary>>
    suspend fun saveSummary(summary: Summary)
    fun observeFlashcards(documentId: String): Flow<List<Flashcard>>
    suspend fun replaceFlashcards(documentId: String, cards: List<Flashcard>)
    suspend fun setFlashcardStatus(id: String, status: FlashcardStatus)
    fun observeQuizzes(documentId: String): Flow<List<Quiz>>
    suspend fun getQuiz(id: String): Quiz?
    suspend fun saveQuiz(quiz: Quiz)
}

fun List<Summary>.ofType(type: SummaryType) = firstOrNull { it.type == type }
