package com.manihq.docmind.domain.model

enum class DocumentType(val label: String) { PDF("PDF"), IMAGE("Image"), TEXT("Text") }

/** Ingestion lifecycle. Only READY documents can be searched semantically and chatted with. */
enum class DocumentStatus(val label: String) {
    IMPORTED("Imported"),
    EXTRACTING("Extracting text"),
    CHUNKING("Chunking"),
    EMBEDDING("Generating embeddings"),
    READY("Ready"),
    FAILED("Failed");

    val isProcessing: Boolean get() = this == IMPORTED || this == EXTRACTING || this == CHUNKING || this == EMBEDDING
}

data class Document(
    val id: String,
    val name: String,
    val filePath: String,
    val mimeType: String,
    val type: DocumentType,
    val sizeBytes: Long,
    val pageCount: Int,
    val status: DocumentStatus,
    /** 0..1 progress of the current processing stage. */
    val progress: Float,
    val errorMessage: String?,
    val isFavorite: Boolean,
    val contentHash: String,
    val importedAt: Long,
    val updatedAt: Long,
    val lastOpenedAt: Long?,
)

data class DocumentPage(val documentId: String, val pageNumber: Int, val text: String, val usedOcr: Boolean)

data class DocumentChunk(
    val id: String,
    val documentId: String,
    val pageNumber: Int,
    val chunkIndex: Int,
    val text: String,
    /** Character offsets of this chunk within its page's normalized text. */
    val startOffset: Int,
    val endOffset: Int,
)

enum class DocumentSort(val label: String) { RECENT("Recently imported"), NAME("Name"), SIZE("Size") }

data class DocumentFilter(
    val query: String = "",
    val type: DocumentType? = null,
    val favoritesOnly: Boolean = false,
    val sort: DocumentSort = DocumentSort.RECENT,
)

/** File metadata read from the system picker before import. */
data class ImportCandidate(val displayName: String, val mimeType: String, val sizeBytes: Long)

object SupportedFormats {
    const val MAX_FILE_BYTES = 50L * 1024 * 1024

    val mimeTypes = arrayOf("application/pdf", "image/jpeg", "image/png", "text/plain")

    fun typeOf(mimeType: String, fileName: String): DocumentType? {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return when {
            mimeType == "application/pdf" || ext == "pdf" -> DocumentType.PDF
            mimeType in setOf("image/jpeg", "image/png") || ext in setOf("jpg", "jpeg", "png") -> DocumentType.IMAGE
            mimeType == "text/plain" || ext == "txt" -> DocumentType.TEXT
            else -> null
        }
    }
}
