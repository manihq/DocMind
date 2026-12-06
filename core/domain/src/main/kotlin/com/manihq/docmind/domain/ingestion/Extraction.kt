package com.manihq.docmind.domain.ingestion

import com.manihq.docmind.domain.model.Document

/** Raw text for one page, before normalisation. Page numbers are 1-based. */
data class RawPage(val pageNumber: Int, val text: String, val usedOcr: Boolean)

/** Extracts per-page text from a stored document, reporting progress page by page. */
interface TextExtractor {
    suspend fun extract(document: Document, onProgress: suspend (done: Int, total: Int) -> Unit): ExtractionResult
}

data class ExtractionResult(val pages: List<RawPage>, val pageCount: Int)

/**
 * Per-page sources for a PDF. Implemented with PdfBox (text layer) and PdfRenderer + ML Kit (OCR) on Android,
 * and with fakes in tests.
 */
interface PdfPageSource : AutoCloseable {
    val pageCount: Int
    /** Text from the PDF's text layer, or empty if the page has none (e.g. a scan). */
    fun textLayer(pageNumber: Int): String
    /** Renders the page and runs OCR on it. Only called when the text layer is insufficient. */
    suspend fun ocr(pageNumber: Int): String
}

/**
 * Hybrid extraction: use the text layer when it has real content, otherwise fall back to OCR for that page only.
 * Pages are processed one at a time so large PDFs never need to be held in memory.
 */
class HybridPdfExtractor(private val minMeaningfulChars: Int = MIN_MEANINGFUL_CHARS) {

    suspend fun extract(source: PdfPageSource, onProgress: suspend (done: Int, total: Int) -> Unit): ExtractionResult {
        val pages = ArrayList<RawPage>(source.pageCount)
        for (page in 1..source.pageCount) {
            val layer = source.textLayer(page)
            val raw = if (TextNormalizer.meaningfulLength(layer) >= minMeaningfulChars) {
                RawPage(page, layer, usedOcr = false)
            } else {
                val ocr = runCatching { source.ocr(page) }.getOrElse { e ->
                    if (e is kotlin.coroutines.cancellation.CancellationException) throw e
                    "" // One unreadable page doesn't fail the document; it just contributes no text.
                }
                // Keep whichever source produced more real text (some pages have a sparse but valid text layer).
                if (TextNormalizer.meaningfulLength(ocr) > TextNormalizer.meaningfulLength(layer)) RawPage(page, ocr, usedOcr = true) else RawPage(page, layer, usedOcr = false)
            }
            pages += raw
            onProgress(page, source.pageCount)
        }
        return ExtractionResult(pages, source.pageCount)
    }

    companion object {
        const val MIN_MEANINGFUL_CHARS = 40
    }
}
