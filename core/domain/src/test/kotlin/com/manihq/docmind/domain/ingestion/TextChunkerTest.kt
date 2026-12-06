package com.manihq.docmind.domain.ingestion

import com.manihq.docmind.domain.model.DocumentPage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class TextChunkerTest {

    private val sentence = "Retrieval finds the most relevant passages for a question. "
    private fun page(n: Int, text: String) = DocumentPage("doc", n, text, false)

    @Test
    fun shortPageIsOneChunk() {
        val chunks = TextChunker().chunk("doc", listOf(page(1, "A short page about embeddings and vector search.")))
        assertEquals(1, chunks.size)
        assertEquals(1, chunks[0].pageNumber)
        assertEquals("doc-c0", chunks[0].id)
    }

    @Test
    fun chunksRespectMaxSizeAndBreakAtSentences() {
        val text = sentence.repeat(60).trim()
        val config = ChunkingConfig(maxChars = 300, overlapChars = 60)
        val chunks = TextChunker(config).chunk("doc", listOf(page(1, text)))
        assertTrue(chunks.size > 1)
        assertTrue(chunks.all { it.text.length <= 300 })
        assertTrue(chunks.dropLast(1).all { it.text.endsWith(".") }, "chunks should end at sentence boundaries")
    }

    @Test
    fun consecutiveChunksOverlap() {
        val text = (1..200).joinToString(" ") { "word$it" }
        val chunker = TextChunker(ChunkingConfig(maxChars = 200, overlapChars = 50))
        val spans = chunker.spans(text)
        assertTrue(spans.size > 2)
        spans.zipWithNext().forEach { (a, b) ->
            assertTrue(b.first < a.second, "next chunk must start before the previous ends")
            assertTrue(a.second - b.first <= 50, "overlap is bounded by the configured size")
            assertTrue(b.first == 0 || text[b.first - 1] == ' ', "chunks start at a word boundary")
        }
        assertEquals(text.length, spans.last().second)
    }

    @Test
    fun chunksNeverCrossPagesAndIndexesAreGlobalAndOrdered() {
        val pages = listOf(page(2, sentence.repeat(10)), page(1, sentence.repeat(10)), page(3, "Short final page with enough characters to keep."))
        val chunks = TextChunker(ChunkingConfig(maxChars = 250, overlapChars = 40)).chunk("doc", pages)
        assertEquals(chunks.indices.toList(), chunks.map { it.chunkIndex })
        assertEquals(chunks.map { it.pageNumber }.sorted(), chunks.map { it.pageNumber })
        assertEquals(setOf(1, 2, 3), chunks.map { it.pageNumber }.toSet())
        chunks.forEach { chunk ->
            val source = pages.first { it.pageNumber == chunk.pageNumber }.text
            assertEquals(chunk.text, source.substring(chunk.startOffset, chunk.endOffset).trim(), "offsets map back to the page text")
        }
    }

    @Test
    fun aSingleVeryLongWordIsHardSplit() {
        val spans = TextChunker(ChunkingConfig(maxChars = 100, overlapChars = 0)).spans("x".repeat(250))
        assertEquals(listOf(0 to 100, 100 to 200, 200 to 250), spans)
    }

    @Test
    fun invalidConfigIsRejectedAndTokenHelperConverts() {
        assertFailsWith<IllegalArgumentException> { ChunkingConfig(maxChars = 200, overlapChars = 150) }
        assertEquals(ChunkingConfig(1200, 200), ChunkingConfig.fromTokens(300, 50))
    }

    @Test
    fun blankPagesProduceNoChunks() {
        assertTrue(TextChunker().chunk("doc", listOf(page(1, "   "))).isEmpty())
    }
}
