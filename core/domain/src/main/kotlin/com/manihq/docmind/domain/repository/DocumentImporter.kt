package com.manihq.docmind.domain.repository

import com.manihq.docmind.domain.model.Document
import com.manihq.docmind.domain.util.Outcome

data class ImportResult(val document: Document, val isDuplicate: Boolean)

/**
 * Copies a user-picked file (a content URI from the Storage Access Framework) into app-managed storage, so the
 * app never depends on temporary URI grants. Identical content is detected by SHA-256 and not imported twice.
 */
interface DocumentImporter {
    suspend fun import(sourceUri: String): Outcome<ImportResult>
}
