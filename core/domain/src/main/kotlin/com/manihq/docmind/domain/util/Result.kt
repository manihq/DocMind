package com.manihq.docmind.domain.util

import kotlin.coroutines.cancellation.CancellationException

/** Typed failures surfaced to the UI. [message] is user-safe; [cause] is for logs only (never document text). */
sealed class DocError(open val message: String, open val cause: Throwable? = null) {
    data class Io(override val message: String = "The file couldn't be read.", override val cause: Throwable? = null) : DocError(message, cause)
    data class Unsupported(override val message: String = "This file type isn't supported. Use PDF, JPG, PNG or TXT.") : DocError(message)
    data class TooLarge(override val message: String = "This file is larger than 50 MB.") : DocError(message)
    data class Extraction(override val message: String = "No text could be extracted from this document.", override val cause: Throwable? = null) : DocError(message, cause)
    data class Network(override val message: String = "Can't reach the AI service. Check your connection.", override val cause: Throwable? = null) : DocError(message, cause)
    data class Ai(override val message: String = "The AI service returned an error.", override val cause: Throwable? = null) : DocError(message, cause)
    data class InvalidAiOutput(override val message: String = "The AI response couldn't be understood. Try again.") : DocError(message)
    data class NotConfigured(override val message: String) : DocError(message)
    data class ConsentRequired(override val message: String = "Allow DocMind to send document excerpts to the AI provider in Settings.") : DocError(message)
    data class NotFound(override val message: String = "This item no longer exists.") : DocError(message)
    data class Validation(override val message: String) : DocError(message)
    data class Database(override val message: String = "Local storage error.", override val cause: Throwable? = null) : DocError(message, cause)
}

class DocException(val error: DocError) : Exception(error.message, error.cause)

sealed class Outcome<out T> {
    data class Success<T>(val value: T) : Outcome<T>()
    data class Failure(val error: DocError) : Outcome<Nothing>()

    fun getOrNull(): T? = (this as? Success)?.value
    fun errorOrNull(): DocError? = (this as? Failure)?.error

    inline fun <R> map(transform: (T) -> R): Outcome<R> = when (this) {
        is Success -> Success(transform(value))
        is Failure -> this
    }
}

/** Runs [block] and maps exceptions to [DocError]; cancellation is always rethrown. */
inline fun <T> outcomeOf(onError: (Throwable) -> DocError, block: () -> T): Outcome<T> = try {
    Outcome.Success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: DocException) {
    Outcome.Failure(e.error)
} catch (e: Throwable) {
    Outcome.Failure(onError(e))
}
