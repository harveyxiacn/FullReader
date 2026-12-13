package com.fullreader.app.data.format

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TxtParserTest {

    private fun sample() = requireNotNull(javaClass.getResourceAsStream("/samples/pg11.txt"))

    @Test fun headingOrQuotedOpeningIsNotTheTitleOfTheEntireBook() {
        for (opening in listOf("第一章 候车室", "CHAPTER II. Home", "“几点了？”", "雨没有停。")) {
            val story = "\n$opening\n“是我。”\n第二章 天晴"
            assertEquals("回家的路", TxtParser.parse(story.byteInputStream(), "回家的路.TXT").title)
        }
        assertEquals("North", TxtParser.parse("TITLE: North\nForeword".byteInputStream(), "file.txt").title)
    }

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

    @Test
    fun chapterizerKeepsNonBlankLeadInBeforeFirstHeading() {
        val text = "\n短前言。\n第 1 章 开始\n正文。"

        val chapters = Chapterizer.chapterize(text)

        assertEquals(2, chapters.size)
        assertEquals("前言", chapters[0].title)
        assertEquals(0L, chapters[0].charOffset)
        assertEquals(text.indexOf("第 1 章").toLong(), chapters[0].charLength.toLong())
        assertEquals("第 1 章 开始", chapters[1].title)
        assertEquals(chapters.indices.toList(), chapters.map { it.index })
    }
}
