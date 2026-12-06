package com.manihq.docmind.domain.ingestion

import com.manihq.docmind.domain.fakes.FakeDocumentRepository
import com.manihq.docmind.domain.fakes.testDocument
import com.manihq.docmind.domain.model.Document
import com.manihq.docmind.domain.model.DocumentStatus
import com.manihq.docmind.domain.util.DocError
import com.manihq.docmind.domain.util.DocException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

private class FakePdf(private val layers: List<String>, private val ocrText: Map<Int, String>, private val ocrFails: Set<Int> = emptySet()) : PdfPageSource {
    val ocrCalls = mutableListOf<Int>()
    override val pageCount = layers.size
    override fun textLayer(pageNumber: Int) = layers[pageNumber - 1]
    override suspend fun ocr(pageNumber: Int): String {
        ocrCalls += pageNumber
        if (pageNumber in ocrFails) error("OCR engine failure")
        return ocrText[pageNumber].orEmpty()
    }
    override fun close() {}
}

class HybridPdfExtractorTest {
    private val goodText = "This page has a proper text layer with plenty of selectable characters."

    @Test
    fun ocrRunsOnlyForPagesWithoutUsableTextAndKeepsPageOrder() = runTest {
        val pdf = FakePdf(listOf(goodText, "   ", "3"), mapOf(2 to "Scanned page recognised by OCR with lots of words here.", 3 to "Another scanned page with recognised text content."))
        val progress = mutableListOf<Pair<Int, Int>>()
        val result = HybridPdfExtractor().extract(pdf) { d, t -> progress += d to t }

        assertEquals(listOf(2, 3), pdf.ocrCalls)
        assertEquals(listOf(1, 2, 3), result.pages.map { it.pageNumber })
        assertEquals(listOf(false, true, true), result.pages.map { it.usedOcr })
        assertEquals(listOf(1 to 3, 2 to 3, 3 to 3), progress)
    }

    @Test
    fun anOcrFailureOnOnePageDoesNotFailTheDocument() = runTest {
        val pdf = FakePdf(listOf(goodText, ""), emptyMap(), ocrFails = setOf(2))
        val result = HybridPdfExtractor().extract(pdf) { _, _ -> }
        assertEquals(listOf(goodText, ""), result.pages.map { it.text })
    }
}

private class FakeExtractor(private val pages: List<RawPage>, private val failWith: Exception? = null, private val hang: Boolean = false) : TextExtractor {
    override suspend fun extract(document: Document, onProgress: suspend (Int, Int) -> Unit): ExtractionResult {
        if (hang) awaitCancellation()
        failWith?.let { throw it }
        pages.forEachIndexed { i, _ -> onProgress(i + 1, pages.size) }
        return ExtractionResult(pages, pages.size)
    }
}

class IngestionPipelineTest {
    private val repo = FakeDocumentRepository().apply { put(testDocument("d", status = DocumentStatus.IMPORTED)) }

    @Test
    fun runsAllStagesAndEndsReady() = runTest {
        val pipeline = IngestionPipeline(repo, FakeExtractor(listOf(RawPage(1, "Page one has enough text to become a chunk of content.", false), RawPage(2, "\n\n", false))), TextChunker())
        assertIs<com.manihq.docmind.domain.util.Outcome.Success<Unit>>(pipeline.process("d"))

        val doc = repo.getDocument("d")!!
        assertEquals(DocumentStatus.READY, doc.status)
        assertEquals(2, doc.pageCount)
        assertEquals(listOf(1), repo.pages["d"]!!.map { it.pageNumber }, "blank pages are dropped")
        assertEquals(1, repo.chunks["d"]!!.size)
        val stages = repo.statusLog.map { it.first }.distinct()
        assertEquals(listOf(DocumentStatus.EXTRACTING, DocumentStatus.CHUNKING, DocumentStatus.READY), stages)
    }

    @Test
    fun runsTheIndexingStepWhenConfigured() = runTest {
        var indexed = false
        val pipeline = IngestionPipeline(repo, FakeExtractor(listOf(RawPage(1, "Some meaningful text for the index.", false))), TextChunker(), IndexingStep { _, progress ->
            progress(1f); indexed = true
        })
        pipeline.process("d")
        assertTrue(indexed)
        assertTrue(repo.statusLog.any { it.first == DocumentStatus.EMBEDDING })
    }

    @Test
    fun documentWithNoTextFailsWithAReason() = runTest {
        val outcome = IngestionPipeline(repo, FakeExtractor(listOf(RawPage(1, "  ", true))), TextChunker()).process("d")
        assertIs<DocError.Extraction>(outcome.errorOrNull())
        assertEquals(DocumentStatus.FAILED, repo.getDocument("d")!!.status)
        assertEquals("No text could be extracted from this document.", repo.getDocument("d")!!.errorMessage)
    }

    @Test
    fun unexpectedErrorsAreRecordedWithoutLeakingDetails() = runTest {
        IngestionPipeline(repo, FakeExtractor(emptyList(), failWith = IllegalStateException("secret page text")), TextChunker()).process("d")
        assertEquals("Processing failed. Try again.", repo.getDocument("d")!!.errorMessage)
    }

    @Test
    fun typedErrorsKeepTheirMessage() = runTest {
        IngestionPipeline(repo, FakeExtractor(emptyList(), failWith = DocException(DocError.Io("The document file is missing."))), TextChunker()).process("d")
        assertEquals("The document file is missing.", repo.getDocument("d")!!.errorMessage)
    }

    @Test
    fun cancellationMarksTheDocumentAsCancelled() = runTest {
        val job = async { IngestionPipeline(repo, FakeExtractor(emptyList(), hang = true), TextChunker()).process("d") }
        testScheduler.runCurrent()
        job.cancel()
        runCatching { job.await() }.exceptionOrNull().let { assertIs<CancellationException>(it) }
        assertEquals(DocumentStatus.FAILED, repo.getDocument("d")!!.status)
        assertEquals("Processing was cancelled.", repo.getDocument("d")!!.errorMessage)
    }

    @Test
    fun missingDocumentIsNotFound() = runTest {
        assertIs<DocError.NotFound>(IngestionPipeline(repo, FakeExtractor(emptyList()), TextChunker()).process("nope").errorOrNull())
    }
}
