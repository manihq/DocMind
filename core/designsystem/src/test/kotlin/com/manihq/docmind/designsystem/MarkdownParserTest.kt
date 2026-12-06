package com.manihq.docmind.designsystem

import com.manihq.docmind.designsystem.component.MarkdownBlock
import com.manihq.docmind.designsystem.component.MarkdownParser
import kotlin.test.Test
import kotlin.test.assertEquals

class MarkdownParserTest {

    @Test
    fun parsesHeadingsListsCodeAndParagraphs() {
        val blocks = MarkdownParser.parse(
            """
            ## Key points
            - First point
            2. Second point

            A paragraph that
            wraps lines.
            ```
            val x = 1
            ```
            > quoted
            """.trimIndent(),
        )
        assertEquals(
            listOf(
                MarkdownBlock.Heading(2, "Key points"),
                MarkdownBlock.Bullet("First point", null),
                MarkdownBlock.Bullet("Second point", "2"),
                MarkdownBlock.Paragraph("A paragraph that wraps lines."),
                MarkdownBlock.Code("val x = 1"),
                MarkdownBlock.Quote("quoted"),
            ),
            blocks,
        )
    }

    @Test
    fun unterminatedCodeFenceWhileStreamingIsStillACodeBlock() {
        assertEquals(listOf(MarkdownBlock.Paragraph("Intro"), MarkdownBlock.Code("partial")), MarkdownParser.parse("Intro\n```\npartial"))
    }
}
