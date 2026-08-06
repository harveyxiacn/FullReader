package com.fullreader.app.ui.reader

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints

/**
 * Line-boundary pagination for one chapter's text.
 *
 * The whole chapter is measured once with unbounded height; the resulting
 * line-start offsets are then grouped into fixed-height pages, so a page is
 * exactly `linesPerPage` consecutive lines. This gives perfectly stable page
 * boundaries regardless of the current screen position.
 */
class PageLayout(
    private val lineStarts: IntArray,
    private val lineCount: Int,
    private val linesPerPage: Int,
    private val charCount: Int,
) {
    val pageCount: Int =
        if (lineCount == 0 || linesPerPage == 0) 0
        else (lineCount + linesPerPage - 1) / linesPerPage

    /** First char offset (into the chapter text) of [page]. */
    fun startOfPage(page: Int): Int {
        if (pageCount == 0) return 0
        val line = (page * linesPerPage).coerceIn(0, lineCount - 1)
        return lineStarts[line]
    }

    /** One-past-the-last char offset of [page]. */
    fun endOfPage(page: Int): Int {
        if (pageCount == 0) return 0
        if (page >= pageCount - 1) return charCount
        val nextLine = ((page + 1) * linesPerPage).coerceIn(0, lineCount)
        return if (nextLine >= lineCount) charCount else lineStarts[nextLine]
    }

    fun pageText(text: String, page: Int): String {
        if (text.isEmpty()) return ""
        return text.substring(startOfPage(page).coerceIn(0, text.length), endOfPage(page))
    }

    /** Page containing [charOffset]; 0 when out of range. */
    fun pageForOffset(charOffset: Int): Int {
        if (pageCount == 0) return 0
        var lo = 0
        var hi = lineCount - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            if (lineStarts[mid] <= charOffset) lo = mid else hi = mid - 1
        }
        val line = if (lineStarts[lo] <= charOffset) lo else 0
        return (line / linesPerPage).coerceIn(0, pageCount - 1)
    }

    companion object {
        /**
         * Measure [text] with unbounded height and split it into pages of
         * `pageHeightPx` (line-height units).
         */
        fun measure(
            measurer: TextMeasurer,
            text: String,
            style: TextStyle,
            pageHeightPx: Int,
        ): PageLayout {
            if (text.isEmpty()) return PageLayout(IntArray(0), 0, 1, 0)
            val layout = measurer.measure(
                AnnotatedString(text),
                style,
                overflow = androidx.compose.ui.text.style.TextOverflow.Clip,
                softWrap = true,
                maxLines = Int.MAX_VALUE,
                constraints = Constraints(maxWidth = Constraints.Infinity, maxHeight = Constraints.Infinity),
            )
            val count = layout.lineCount
            if (count == 0) return PageLayout(IntArray(0), 0, 1, text.length)
            val starts = IntArray(count) { layout.getLineStart(it) }
            val lineHeightPx = layout.getLineBottom(0) - layout.getLineTop(0)
            val perPage = maxOf(1, (pageHeightPx / lineHeightPx.coerceAtLeast(1f)).toInt())
            return PageLayout(starts, count, perPage, text.length)
        }
    }
}
