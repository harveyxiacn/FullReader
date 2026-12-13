package com.fullreader.app.ui.reader

import com.fullreader.app.data.books.ReadingProgress
import com.fullreader.app.data.format.TxtParser
import org.junit.Assert.assertEquals
import org.junit.Test

class ListenPositionTest {
    private val book = TxtParser.parse(
        "第一章 雨\n候车室只剩一盏灯。\n第二章 风\n林晚说：“别怕。”".byteInputStream(),
        "候车室.txt",
    )

    @Test fun aCompletedAudiobookRestartsButPlainReadingKeepsTheLastPage() {
        val last = book.text.length.toLong()
        val progress = ReadingProgress("book", 1, last, 0)
        assertEquals(0L, resolveOffset(book, progress, listenNow = true))
        assertEquals(last - 1, resolveOffset(book, progress, listenNow = false))
    }

    @Test fun evenOneCharacterLeftResumesAtThatCharacter() {
        val last = book.text.lastIndex.toLong()
        assertEquals(last, resolveOffset(book, ReadingProgress("book", 0, last, 0), true))
        val heading = book.chapters.last().charOffset
        assertEquals(heading, resolveOffset(book, ReadingProgress("book", 1, heading, 0), true))
    }
}
