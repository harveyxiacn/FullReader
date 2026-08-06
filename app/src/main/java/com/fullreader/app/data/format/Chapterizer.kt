package com.fullreader.app.data.format

import com.fullreader.app.data.books.BookChapter

/**
 * Splits a plain-text stream into chapters by recognizing common novel
 * chapter-heading patterns (Chinese web-novel and Western book styles).
 */
object Chapterizer {

    // "第...章/节/卷/回/部/集/篇/话/幕" — optionally followed by a title
    private val ChineseHeading = Regex(
        "^(序章|楔子|序言|前言|引子|尾声|后记|番外|正文|第\\s*[0-9０-９一二三四五六七八九十百千万零〇两]+\\s*[章节卷回部集篇话幕]\\s*.*)$"
    )
    // "Chapter 1", "CHAPTER ONE", "1. ", "Part I", "CHAPTER I. Down the Rabbit-Hole" ...
    private val EnglishHeading = Regex(
        "^(chapter\\s+(?:\\d+|[ivxlcdm]+)\\b.*|part\\s+[ivxlcdm]+\\b.*|\\d+[.、．]\\s*.+|prologue|epilogue|foreword|introduction|contents)$",
        RegexOption.IGNORE_CASE
    )
    private val AnyHeading = Regex("^(第.+[章节卷回部集篇话幕].*|chapter\\s+.*)$", RegexOption.IGNORE_CASE)

    /**
     * Produce chapters. [minHeadingLines] consecutive heading lines are skipped
     * so a title page / front matter block is not misinterpreted as many chapters.
     */
    fun chapterize(text: String): List<BookChapter> {
        if (text.isEmpty()) return emptyList()
        val starts = findHeadingOffsets(text)
        if (starts.isEmpty()) {
            return listOf(BookChapter(0, "正文", 0L, text.length))
        }

        val chapters = ArrayList<BookChapter>(starts.size + 1)
        if (starts.first() > 40) {
            chapters.add(BookChapter(0, "前言", 0L, starts.first()))
        }
        var idx = if (starts.first() > 40) 1 else 0
        for (i in starts.indices) {
            val begin = starts[i]
            val end = if (i + 1 < starts.size) starts[i + 1] else text.length
            val title = headingTitle(text.substring(begin, minOf(begin + 120, end)))
            chapters.add(BookChapter(idx, title, begin.toLong(), end - begin))
            idx++
        }
        return chapters
    }

    /** True if the line at [offset] looks like a chapter heading. */
    fun isHeading(text: String, offset: Int): Boolean {
        val lineStart = if (offset > 0) text.lastIndexOf('\n', offset - 1) + 1 else 0
        val lineEnd = text.indexOf('\n', offset).let { if (it < 0) text.length else it }
        val line = text.substring(lineStart, lineEnd).trim()
        if (line.length !in 2..80) return false
        return ChineseHeading.matches(line) || EnglishHeading.matches(line)
    }

    private fun findHeadingOffsets(text: String): List<Int> {
        val result = ArrayList<Int>()
        var lineStart = 0
        val n = text.length
        while (lineStart < n) {
            val lineEnd = text.indexOf('\n', lineStart).let { if (it < 0) n else it }
            val line = text.substring(lineStart, lineEnd).trim()
            if (line.length in 2..80 && (ChineseHeading.matches(line) || EnglishHeading.matches(line))) {
                result.add(lineStart)
            }
            lineStart = lineEnd + 1
        }
        return result
    }

    private fun headingTitle(line: String): String {
        val trimmed = line.trim()
        return when {
            trimmed.length > 40 -> trimmed.take(40)
            else -> trimmed
        }
    }
}
