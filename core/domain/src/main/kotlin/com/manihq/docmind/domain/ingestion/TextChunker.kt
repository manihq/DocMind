package com.manihq.docmind.domain.ingestion

import com.manihq.docmind.domain.model.DocumentChunk
import com.manihq.docmind.domain.model.DocumentPage

/**
 * Chunking configuration in characters. Roughly 4 characters per token for English text, so the defaults
 * (1,200 chars, 200 overlap) are about 300 tokens with ~50 tokens of overlap — small enough for precise retrieval,
 * large enough to keep a paragraph's meaning together.
 */
data class ChunkingConfig(val maxChars: Int = 1200, val overlapChars: Int = 200, val minChars: Int = 40) {
    init {
        require(maxChars >= 100) { "maxChars must be at least 100" }
        require(overlapChars in 0 until maxChars / 2) { "overlap must be smaller than half the chunk size" }
        require(minChars in 0..maxChars)
    }

    companion object {
        const val CHARS_PER_TOKEN = 4
        fun fromTokens(maxTokens: Int, overlapTokens: Int) = ChunkingConfig(maxTokens * CHARS_PER_TOKEN, overlapTokens * CHARS_PER_TOKEN)
    }
}

/**
 * Splits normalised pages into overlapping chunks.
 *
 * - Chunks never cross a page boundary, so every chunk has one exact page number for citations.
 * - Boundaries prefer paragraph breaks, then sentence ends, then whitespace; words are never cut unless a single
 *   "word" is longer than the chunk.
 * - Each chunk after the first on a page starts [ChunkingConfig.overlapChars] before the previous one ended (snapped
 *   forward to a word start) so context spanning the boundary is retrievable from either chunk.
 * - Chunk indexes are global and ordered by page then position; offsets point into the page text.
 */
class TextChunker(private val config: ChunkingConfig = ChunkingConfig()) {

    fun chunk(documentId: String, pages: List<DocumentPage>, idFor: (index: Int) -> String = { "$documentId-c$it" }): List<DocumentChunk> {
        val chunks = mutableListOf<DocumentChunk>()
        for (page in pages.sortedBy { it.pageNumber }) {
            for ((start, end) in spans(page.text)) {
                val text = page.text.substring(start, end).trim()
                if (text.length < config.minChars && chunks.isNotEmpty() && chunks.last().pageNumber == page.pageNumber) continue
                if (text.isEmpty()) continue
                chunks += DocumentChunk(idFor(chunks.size), documentId, page.pageNumber, chunks.size, text, start, end)
            }
        }
        return chunks
    }

    /** Character spans [start, end) covering [text]. Visible for testing. */
    fun spans(text: String): List<Pair<Int, Int>> {
        if (text.isBlank()) return emptyList()
        val result = mutableListOf<Pair<Int, Int>>()
        var start = skipWhitespace(text, 0)
        while (start < text.length) {
            val hardEnd = minOf(start + config.maxChars, text.length)
            val end = if (hardEnd == text.length) text.length else bestBreak(text, start, hardEnd)
            result += start to end
            if (end >= text.length) break
            var next = maxOf(end - config.overlapChars, start + 1)
            // Snap the overlap start forward to the beginning of a word.
            if (next in 1 until end && !text[next - 1].isWhitespace()) {
                val ws = text.indexOfFirst(next) { it.isWhitespace() }
                next = if (ws in next until end) ws else end
            }
            start = skipWhitespace(text, next)
        }
        return result
    }

    private fun bestBreak(text: String, start: Int, hardEnd: Int): Int {
        val minEnd = start + config.maxChars / 2
        text.lastIndexOf("\n\n", hardEnd).takeIf { it >= minEnd }?.let { return it }
        for (i in hardEnd - 1 downTo minEnd) {
            val c = text[i]
            if ((c == '.' || c == '!' || c == '?') && (i + 1 >= text.length || text[i + 1].isWhitespace())) return i + 1
        }
        for (i in hardEnd - 1 downTo minEnd) if (text[i].isWhitespace()) return i
        return hardEnd
    }

    private fun skipWhitespace(text: String, from: Int): Int {
        var i = from
        while (i < text.length && text[i].isWhitespace()) i++
        return i
    }

    private inline fun String.indexOfFirst(from: Int, predicate: (Char) -> Boolean): Int {
        for (i in from until length) if (predicate(this[i])) return i
        return -1
    }
}
