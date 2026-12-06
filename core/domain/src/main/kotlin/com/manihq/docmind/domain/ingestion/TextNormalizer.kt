package com.manihq.docmind.domain.ingestion

/**
 * Cleans extracted text while keeping its structure:
 * - normalises line endings and Unicode spaces, strips control characters;
 * - re-joins words hyphenated across line breaks ("infor-\nmation" -> "information");
 * - drops obvious artefacts: lines that are only a page number ("12", "- 12 -", "Page 3 of 10");
 * - joins lines that were wrapped by the PDF layout, but keeps blank-line paragraph boundaries and list items.
 */
object TextNormalizer {
    private val pageNumberLine = Regex("""^\s*(?:[-–—]\s*)?(?:page\s+)?\d{1,4}(?:\s+of\s+\d{1,4})?(?:\s*[-–—])?\s*$""", RegexOption.IGNORE_CASE)
    private val listItem = Regex("""^\s*(?:[-•*▪◦]|\d{1,3}[.)]|[a-zA-Z][.)])\s+""")
    private val hyphenBreak = Regex("""(\p{L})-\n(\p{Ll})""")
    private val controlChars = Regex("""[\u0000-\u0008\u000B\u000E-\u001F\u007F​﻿]""")
    private val spaces = Regex("""[ \t  -   　]+""")

    fun normalize(raw: String): String {
        if (raw.isBlank()) return ""
        val text = raw
            .replace("\r\n", "\n").replace('\r', '\n').replace('\u000C', '\n')
            .replace(controlChars, "")
            .replace(hyphenBreak, "$1$2")

        val paragraphs = mutableListOf<String>()
        val current = StringBuilder()
        fun flush() {
            if (current.isNotBlank()) paragraphs += current.toString().trim()
            current.clear()
        }
        for (rawLine in text.split('\n')) {
            val line = rawLine.replace(spaces, " ").trim()
            when {
                line.isEmpty() -> flush()
                pageNumberLine.matches(line) -> Unit
                listItem.containsMatchIn(line) -> { flush(); current.append(line) }
                else -> {
                    if (current.isNotEmpty()) current.append(' ')
                    current.append(line)
                }
            }
        }
        flush()
        return paragraphs.joinToString("\n\n")
    }

    /** Characters that carry meaning (letters/digits); used to decide whether a page needs OCR. */
    fun meaningfulLength(text: String): Int = text.count { it.isLetterOrDigit() }
}
