package com.fullreader.app.data.format

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TxtParserTest {

    private fun sample() = requireNotNull(javaClass.getResourceAsStream("/samples/pg11.txt"))

    @Test
    fun parsesTxtAndFindsChapters() {
        val book = TxtParser.parse(sample(), "pg11.txt")

        assertEquals("TXT", book.formatName)
        assertEquals("zh-CN", book.language)
        assertTrue(book.title.contains("ALICE", ignoreCase = true))
        assertTrue(book.text.contains("CHAPTER I"))
        assertTrue(book.text.contains("Alice"))
        assertTrue(book.text.length > 50_000)
    }

    @Test
    fun chaptersAreOrderedAndNonOverlapping() {
        val book = TxtParser.parse(sample(), "pg11.txt")
        assertTrue("expected chapters, got ${book.chapters.size}", book.chapters.isNotEmpty())

        var previousEnd = -1L
        for (chapter in book.chapters) {
            assertTrue("chapter offset must advance", chapter.charOffset >= previousEnd)
            previousEnd = chapter.charOffset + chapter.charLength
        }
        assertEquals(book.text.length.toLong(), previousEnd)
    }
}
