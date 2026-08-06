package com.fullreader.app.data.format

import com.fullreader.app.data.books.BookChapter

/**
 * Normalized output of every format parser: one plain-text stream plus a
 * list of chapter ranges (offsets in chars into [text]).
 */
data class ParsedBook(
    val title: String,
    val author: String,
    val language: String,
    val description: String,
    val text: String,
    val chapters: List<BookChapter>,
    val coverBytes: ByteArray? = null,
    val formatName: String = "",
) {
    fun chapterAt(offset: Long): Int {
        if (chapters.isEmpty()) return 0
        var lo = 0
        var hi = chapters.size - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            if (chapters[mid].charOffset <= offset) lo = mid else hi = mid - 1
        }
        return lo
    }
}
