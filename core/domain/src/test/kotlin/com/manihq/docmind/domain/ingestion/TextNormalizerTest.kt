package com.manihq.docmind.domain.ingestion

import kotlin.test.Test
import kotlin.test.assertEquals

class TextNormalizerTest {

    @Test
    fun joinsWrappedLinesButKeepsParagraphs() {
        val raw = "Retrieval augmented\ngeneration combines\nsearch and LLMs.\n\nSecond   paragraph\twith  spaces."
        assertEquals("Retrieval augmented generation combines search and LLMs.\n\nSecond paragraph with spaces.", TextNormalizer.normalize(raw))
    }

    @Test
    fun repairsHyphenatedLineBreaksAndDropsPageNumbers() {
        val raw = "The infor-\nmation retrieval\n\n12\n\nPage 3 of 10\n- 4 -\nNext section"
        assertEquals("The information retrieval\n\nNext section", TextNormalizer.normalize(raw))
    }

    @Test
    fun keepsListItemsOnTheirOwnLinesAndNormalisesLineEndings() {
        val raw = "Steps:\r\n- Import\r\n- Extract\r\n2. Chunk\rDone"
        assertEquals("Steps:\n\n- Import\n\n- Extract\n\n2. Chunk Done", TextNormalizer.normalize(raw))
    }

    @Test
    fun stripsControlCharactersAndHandlesBlankInput() {
        assertEquals("", TextNormalizer.normalize("  \n\t "))
        assertEquals("Clean text", TextNormalizer.normalize("﻿Clean\u0007 text​"))
        assertEquals(4, TextNormalizer.meaningfulLength("a b-c 1!"))
    }
}
