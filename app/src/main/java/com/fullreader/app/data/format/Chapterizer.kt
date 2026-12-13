package com.fullreader.app.data.format

import com.fullreader.app.data.books.BookChapter

/**
 * Splits a plain-text stream into chapters by recognizing common novel
 * chapter-heading patterns (Chinese web-novel and Western book styles).
 *
 * A second responsibility is bounding chapter size. Pagination measures one
 * chapter at a time, so a chapter's length directly sets how long the reader
 * waits before the first page appears. A headingless TXT would otherwise be a
 * single chapter covering the entire book — several million characters, tens of
 * seconds of measuring — so long runs are cut into synthetic sections at
 * paragraph boundaries. Books with real headings keep their real chapters;
 * only a pathologically long one is subdivided.
 */
object Chapterizer {

    // "第...章/节/卷/回/部/集/篇/话/幕" — optionally followed by a title
    private val ChineseHeading = Regex(
        "^(序章|楔子|序言|前言|引子|尾声|后记|番外|正文|第\\s*[0-9０-９一二三四五六七八九十百千万零〇两]+\\s*[章节卷回部集篇话幕]\\s*.*)$"
    )
    // "Chapter 1", "CHAPTER ONE", "1. ", "Part I", "CHAPTER I. Down the Rabbit-Hole" ...
    private val EnglishHeading = Regex(
        "^(chapter\\s+(?:\\d+|[ivxlcdm]+)\\b.*|part\\s+[ivxlcdm]+\\b.*|\\d{1,4}[.、．]\\s*.+|prologue|epilogue|foreword|introduction|contents)$",
        RegexOption.IGNORE_CASE
    )

    /**
     * Text with no detected headings shorter than this stays one 正文 chapter —
     * splitting a short story into sections would just add noise to the TOC.
     */
    private const val SINGLE_CHAPTER_LIMIT = 60_000

    /** Target size of a synthetic section cut from headingless text. */
    private const val SECTION_TARGET = 20_000

    /**
     * A real chapter longer than this is subdivided anyway. Legitimate chapters
     * this long are rare; a broken heading pattern producing one is not.
     */
    private const val MAX_CHAPTER_CHARS = 120_000

    /** Produce chapters, then bound their size. */
    fun chapterize(text: String): List<BookChapter> {
        if (text.isEmpty()) return emptyList()
        val starts = findHeadingOffsets(text)
        if (starts.isEmpty()) {
            return if (text.length <= SINGLE_CHAPTER_LIMIT) {
                listOf(BookChapter(0, "正文", 0L, text.length))
            } else {
                sections(text, 0, text.length, SECTION_TARGET) { i -> "第 ${i + 1} 节" }
            }
        }

        val raw = ArrayList<BookChapter>(starts.size + 1)
        // Keep every non-blank lead-in reachable. PDF extraction often puts a
        // title or a short foreword immediately before the first detected
        // heading, so a length threshold can otherwise make offset zero
        // unreachable through the table of contents.
        if (text.substring(0, starts.first()).isNotBlank()) {
            raw.add(BookChapter(0, "前言", 0L, starts.first()))
        }
        for (i in starts.indices) {
            val begin = starts[i]
            val end = if (i + 1 < starts.size) starts[i + 1] else text.length
            val title = headingTitle(text.substring(begin, minOf(begin + 120, end)))
            raw.add(BookChapter(0, title, begin.toLong(), end - begin))
        }
        return bound(text, raw)
    }

    /** Re-index [chapters], subdividing any that exceed [MAX_CHAPTER_CHARS]. */
    private fun bound(text: String, chapters: List<BookChapter>): List<BookChapter> {
        val out = ArrayList<BookChapter>(chapters.size)
        for (ch in chapters) {
            if (ch.charLength <= MAX_CHAPTER_CHARS) {
                out.add(ch.copy(index = out.size))
                continue
            }
            val begin = ch.charOffset.toInt()
            val parts = sections(text, begin, begin + ch.charLength, SECTION_TARGET) { i ->
                if (i == 0) ch.title else "${ch.title}（${i + 1}）"
            }
            parts.forEach { out.add(it.copy(index = out.size)) }
        }
        return out
    }

    /**
     * Cut `[from, to)` into ~[target]-char sections, each ending at the first
     * paragraph break at or after the target so a section never starts
     * mid-sentence. Indices are assigned by the caller via [bound].
     */
    private fun sections(
        text: String,
        from: Int,
        to: Int,
        target: Int,
        title: (Int) -> String,
    ): List<BookChapter> {
        val out = ArrayList<BookChapter>()
        var start = from
        var i = 0
        while (start < to) {
            var end = (start + target).coerceAtMost(to)
            if (end < to) {
                // Extend to the next paragraph break, but not indefinitely.
                val limit = (end + target / 2).coerceAtMost(to)
                val nl = text.indexOf('\n', end)
                end = if (nl in end until limit) nl + 1 else end
            }
            out.add(BookChapter(i, title(i), start.toLong(), end - start))
            start = end
            i++
        }
        return out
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

    /**
     * The caller hands in the heading plus up to 120 chars of the body that
     * follows it, so cut at the first newline — otherwise every TOC entry
     * trails off into the opening sentence of its chapter.
     */
    private fun headingTitle(block: String): String {
        val firstLine = block.substringBefore('\n').trim()
        return if (firstLine.length > 40) firstLine.take(40) else firstLine
    }
}
