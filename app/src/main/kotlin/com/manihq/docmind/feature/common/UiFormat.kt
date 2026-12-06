package com.manihq.docmind.feature.common

import android.text.format.DateUtils
import com.manihq.docmind.designsystem.component.FileKind
import com.manihq.docmind.designsystem.component.StatusTone
import com.manihq.docmind.domain.model.Document
import com.manihq.docmind.domain.model.DocumentStatus
import com.manihq.docmind.domain.model.DocumentType
import java.util.Locale

fun DocumentType.fileKind() = when (this) {
    DocumentType.PDF -> FileKind.Pdf
    DocumentType.IMAGE -> FileKind.Image
    DocumentType.TEXT -> FileKind.Text
}

fun DocumentStatus.label() = when (this) {
    DocumentStatus.IMPORTED -> "Queued"
    DocumentStatus.EXTRACTING -> "Extracting text"
    DocumentStatus.CHUNKING -> "Chunking"
    DocumentStatus.EMBEDDING -> "Indexing"
    DocumentStatus.READY -> "Ready"
    DocumentStatus.FAILED -> "Failed"
}

fun DocumentStatus.tone() = when (this) {
    DocumentStatus.READY -> StatusTone.Success
    DocumentStatus.FAILED -> StatusTone.Error
    DocumentStatus.IMPORTED -> StatusTone.Neutral
    else -> StatusTone.Working
}

fun formatBytes(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> String.format(Locale.getDefault(), "%.0f KB", bytes / 1024.0)
    else -> String.format(Locale.getDefault(), "%.1f MB", bytes / (1024.0 * 1024))
}

fun relativeTime(millis: Long, now: Long = System.currentTimeMillis()): String =
    DateUtils.getRelativeTimeSpanString(millis, now, DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE).toString()

fun Document.subtitle(): String = buildString {
    append(type.name)
    append(" · ").append(formatBytes(sizeBytes))
    if (pageCount > 0) append(" · ").append(pageCount).append(if (pageCount == 1) " page" else " pages")
    append(" · ").append(relativeTime(importedAt))
}

/** Progress shown on list items only while processing. */
fun Document.visibleProgress(): Float? = if (status.isProcessing) progress else null
