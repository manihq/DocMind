package com.manihq.docmind.data.db

import com.manihq.docmind.domain.model.Document
import com.manihq.docmind.domain.model.DocumentChunk
import com.manihq.docmind.domain.model.DocumentPage
import com.manihq.docmind.domain.model.DocumentStatus
import com.manihq.docmind.domain.model.DocumentType

internal inline fun <reified E : Enum<E>> enumOr(name: String?, default: E): E = enumValues<E>().firstOrNull { it.name == name } ?: default

internal fun DocumentEntity.toDomain() = Document(
    id = id, name = name, filePath = filePath, mimeType = mimeType, type = enumOr(type, DocumentType.TEXT), sizeBytes = size,
    pageCount = pageCount, status = enumOr(status, DocumentStatus.FAILED), progress = progress, errorMessage = errorMessage,
    isFavorite = isFavorite, contentHash = contentHash, importedAt = importedAt, updatedAt = updatedAt, lastOpenedAt = lastOpenedAt,
)

internal fun Document.toEntity() = DocumentEntity(
    id = id, name = name, filePath = filePath, mimeType = mimeType, type = type.name, size = sizeBytes, pageCount = pageCount,
    status = status.name, progress = progress, errorMessage = errorMessage, isFavorite = isFavorite, contentHash = contentHash,
    importedAt = importedAt, updatedAt = updatedAt, lastOpenedAt = lastOpenedAt,
)

internal fun DocumentPageEntity.toDomain() = DocumentPage(documentId, pageNumber, extractedText, usedOcr)
internal fun DocumentPage.toEntity() = DocumentPageEntity("$documentId:$pageNumber", documentId, pageNumber, text, usedOcr)

internal fun DocumentChunkEntity.toDomain() = DocumentChunk(id, documentId, pageNumber, chunkIndex, content, startOffset, endOffset)
internal fun DocumentChunk.toEntity() = DocumentChunkEntity(id, documentId, pageNumber, chunkIndex, text, startOffset, endOffset)
