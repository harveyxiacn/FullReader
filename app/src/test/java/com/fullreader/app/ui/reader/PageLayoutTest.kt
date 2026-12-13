package com.fullreader.app.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [PageLayout] is constructed directly from an [IntArray] here rather than
 * via [Paginator], because [Paginator] needs a `TextMeasurer` which only
 * works on a real Android text stack - out of reach for a plain JVM unit
 * test. [PageLayout] itself has no Android dependency, so its boundary
 * arithmetic and binary search can be verified in isolation.
 */
class PageLayoutTest {

    @Test fun `pageCount matches pageStarts size`() {
        assertEquals(3, PageLayout(intArrayOf(0, 10, 25), 40).pageCount)
        assertEquals(1, PageLayout(intArrayOf(0), 40).pageCount)
        assertEquals(0, PageLayout(IntArray(0), 0).pageCount)
    }

    @Test fun `startOfPage and endOfPage give contiguous non-overlapping ranges`() {
        val layout = PageLayout(intArrayOf(0, 10, 25), 40)

        assertEquals(0, layout.startOfPage(0))
        assertEquals(10, layout.endOfPage(0))

        assertEquals(10, layout.startOfPage(1))
        assertEquals(25, layout.endOfPage(1))

        assertEquals(25, layout.startOfPage(2))
        // Last page always ends exactly at charCount, not at some stored offset.
        assertEquals(40, layout.endOfPage(2))
    }

    @Test fun `startOfPage and endOfPage coerce out-of-range pages instead of throwing`() {
        val layout = PageLayout(intArrayOf(0, 10, 25), 40)

        assertEquals(layout.startOfPage(2), layout.startOfPage(99))
        assertEquals(layout.endOfPage(2), layout.endOfPage(99))
        assertEquals(layout.startOfPage(0), layout.startOfPage(-5))
        assertEquals(layout.endOfPage(0), layout.endOfPage(-5))
    }

    @Test fun `pageText round-trip reproduces the original string exactly`() {
        val text = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcde"
        val layout = PageLayout(intArrayOf(0, 10, 25), text.length)

        val rebuilt = (0 until layout.pageCount).joinToString("") { layout.pageText(text, it) }
        assertEquals(text, rebuilt)
    }

    @Test fun `pageText handles empty text and empty layout safely`() {
        assertEquals("", PageLayout(IntArray(0), 0).pageText("", 0))
        assertEquals("", PageLayout(intArrayOf(0), 0).pageText("", 3))
    }

    @Test fun `pageForOffset finds the page starting exactly at charOffset`() {
        val layout = PageLayout(intArrayOf(0, 10, 25), 40)

        assertEquals(0, layout.pageForOffset(0))
        assertEquals(1, layout.pageForOffset(10))
        assertEquals(2, layout.pageForOffset(25))
    }

    @Test fun `pageForOffset finds the page for a mid-page offset`() {
        val layout = PageLayout(intArrayOf(0, 10, 25), 40)

        assertEquals(0, layout.pageForOffset(5))
        assertEquals(1, layout.pageForOffset(17))
        assertEquals(2, layout.pageForOffset(39))
    }

    @Test fun `pageForOffset clamps offsets past the end to the last page`() {
        val layout = PageLayout(intArrayOf(0, 10, 25), 40)

        assertEquals(2, layout.pageForOffset(40))
        assertEquals(2, layout.pageForOffset(1_000_000))
    }

    @Test fun `pageForOffset clamps negative offsets to the first page`() {
        val layout = PageLayout(intArrayOf(0, 10, 25), 40)

        assertEquals(0, layout.pageForOffset(-1))
        assertEquals(0, layout.pageForOffset(-1_000))
    }

    @Test fun `degenerate empty pageStarts never throws and reports zero pages`() {
        val layout = PageLayout(IntArray(0), 0)

        assertEquals(0, layout.pageCount)
        assertEquals(0, layout.startOfPage(0))
        assertEquals(0, layout.endOfPage(0))
        assertEquals(0, layout.pageForOffset(0))
        assertEquals(0, layout.pageForOffset(-5))
        assertEquals("", layout.pageText("anything", 0))
    }

    @Test fun `single page covers the whole text`() {
        val layout = PageLayout(intArrayOf(0), 12)

        assertEquals(1, layout.pageCount)
        assertEquals(0, layout.startOfPage(0))
        assertEquals(12, layout.endOfPage(0))
        assertEquals(0, layout.pageForOffset(0))
        assertEquals(0, layout.pageForOffset(6))
        assertEquals(0, layout.pageForOffset(12))
    }

    @Test fun `binary search is consistent across every offset of a larger layout`() {
        val starts = intArrayOf(0, 7, 8, 20, 21, 22, 50)
        val charCount = 80
        val layout = PageLayout(starts, charCount)

        for (offset in 0 until charCount) {
            val page = layout.pageForOffset(offset)
            assertTrue(
                "offset $offset resolved to page $page outside [${layout.startOfPage(page)}, ${layout.endOfPage(page)})",
                offset >= layout.startOfPage(page) && offset < layout.endOfPage(page),
            )
        }
    }
}
