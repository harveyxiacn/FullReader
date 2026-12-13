package com.fullreader.app.data.format

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EpubParserTest {

    private fun sample() = requireNotNull(javaClass.getResourceAsStream("/samples/pg11.epub"))

    @Test
    fun parsesEpubMetadataTextAndCover() {
        val book = EpubParser.parse(sample(), "pg11.epub")

        assertEquals("Alice's Adventures in Wonderland", book.title)
        assertEquals("EPUB", book.formatName)
        assertTrue(book.author.contains("Lewis Carroll"))
        assertTrue(book.text.contains("CHAPTER I"))
        assertTrue(book.text.contains("Down the Rabbit-Hole"))
        assertTrue(book.text.length > 50_000)
        assertNotNull("cover should be extracted", book.coverBytes)
        assertTrue(book.coverBytes!!.size > 100)
    }

    @Test
    fun epubProducesSpineChapters() {
        val book = EpubParser.parse(sample(), "pg11.epub")
        assertTrue("expected >=10 spine chapters, got ${book.chapters.size}", book.chapters.size >= 10)

        var previousEnd = -1L
        for (chapter in book.chapters) {
            assertTrue("chapter offset must advance", chapter.charOffset >= previousEnd)
            previousEnd = chapter.charOffset + chapter.charLength
        }
        assertEquals(book.text.length.toLong(), previousEnd)
        assertEquals(book.chapters.indices.toList(), book.chapters.map { it.index })
    }
}
