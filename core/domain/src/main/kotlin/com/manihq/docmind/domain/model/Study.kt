package com.manihq.docmind.domain.model

import kotlinx.serialization.Serializable

enum class SummaryType(val label: String) { SHORT("Short summary"), DETAILED("Detailed summary"), KEY_POINTS("Key points"), STRUCTURED("Study guide") }

/** Structured summary generated as validated JSON. */
@Serializable
data class SummarySections(
    val shortSummary: String,
    val keyPoints: List<String> = emptyList(),
    val definitions: List<Definition> = emptyList(),
    val actionItems: List<String> = emptyList(),
    val chapters: List<ChapterSummary> = emptyList(),
)

@Serializable data class Definition(val term: String, val meaning: String)
@Serializable data class ChapterSummary(val title: String, val summary: String, val pages: String = "")

data class Summary(val id: String, val documentId: String, val type: SummaryType, val content: String, val createdAt: Long, val providerLabel: String)

enum class Difficulty(val label: String) { EASY("Easy"), MEDIUM("Medium"), HARD("Hard") }

enum class FlashcardStatus { NEW, KNOWN, REVIEW }

data class Flashcard(
    val id: String,
    val documentId: String,
    val question: String,
    val answer: String,
    val difficulty: Difficulty,
    val sourcePage: Int?,
    val status: FlashcardStatus,
)

data class Quiz(val id: String, val documentId: String, val title: String, val difficulty: Difficulty, val createdAt: Long, val questions: List<QuizQuestion>)

data class QuizQuestion(
    val id: String,
    val quizId: String,
    val question: String,
    val options: List<String>,
    val correctIndex: Int,
    val explanation: String,
    val sourcePage: Int?,
)
