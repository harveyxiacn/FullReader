package com.fullreader.app.data.format

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MobiParserTest {

    private fun sample() = requireNotNull(javaClass.getResourceAsStream("/samples/pg11.mobi"))

    @Test
    fun parsesMobiMetadata() {
        val book = MobiParser().parse(sample(), "pg11.mobi")

        assertEquals("Alice's Adventures in Wonderland", book.title)
        assertEquals("MOBI", book.formatName)
        assertEquals("en-US", book.language)
    }

    @Test
    fun decompressesPalmDocLz77Text() {
        val book = MobiParser().parse(sample(), "pg11.mobi")

        assertTrue("text too short", book.text.length > 50_000)
        assertTrue("missing body text", book.text.contains("Down the Rabbit-Hole"))
        assertTrue("missing author name in body", book.text.contains("Alice"))
    }

    @Test
    fun detectsChapters() {
        val book = MobiParser().parse(sample(), "pg11.mobi")
        assertTrue("expected >=10 chapters, got ${book.chapters.size}", book.chapters.size >= 10)

        var previousEnd = -1L
        for (chapter in book.chapters) {
            assertTrue("chapter offset must advance", chapter.charOffset >= previousEnd)
            previousEnd = chapter.charOffset + chapter.charLength
        }
        assertEquals(book.text.length.toLong(), previousEnd)
    }
}
