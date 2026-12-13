package com.fullreader.app.ui.reader

/**
 * Page-boundary lookup for one chapter's text.
 *
 * This class is deliberately dumb: it only stores the char offset where each
 * page begins ([pageStarts]) and answers range queries over it. All the
 * expensive work — measuring text at the real page width, walking display
 * lines, deciding where a page should break — happens once, off the main
 * thread, in [Paginator]. Splitting the two responsibilities means:
 *  - [Paginator] can be `suspend` and cancellable without this class caring.
 *  - This class can be unit-tested on the JVM by constructing it directly
 *    from an [IntArray], no `TextMeasurer` (and therefore no Android
 *    framework) required. See PageLayoutTest.
 *  - Lookups used on every pager-settle / TTS-follow tick (`pageForOffset`,
 *    `startOfPage`) stay O(log pageCount) and allocation-free.
 *
 * [pageStarts] must be sorted ascending, with `pageStarts[0] == 0` whenever
 * it is non-empty — [Paginator] guarantees this invariant when building a
 * layout. Every query method below tolerates an out-of-range page or char
 * offset by coercing rather than throwing: page indices arriving from a
 * `HorizontalPager` or TTS playback offset can legitimately be one frame
 * stale relative to a layout that was just rebuilt (e.g. after a font-size
 * change), and the reader must never crash on that race.
 */
class PageLayout(
    private val pageStarts: IntArray,
    private val charCount: Int,
) {
    /** Number of pages; 0 for empty chapter text (no pages to show). */
    val pageCount: Int = pageStarts.size

    /** First char offset (into the chapter text) of [page]. */
    fun startOfPage(page: Int): Int {
        if (pageCount == 0) return 0
        return pageStarts[page.coerceIn(0, pageCount - 1)]
    }

    /** One-past-the-last char offset of [page]. */
    fun endOfPage(page: Int): Int {
        if (pageCount == 0) return 0
        val p = page.coerceIn(0, pageCount - 1)
        return if (p == pageCount - 1) charCount else pageStarts[p + 1]
    }

    /**
     * Substring of [text] covered by [page]. Coerces against `text.length`
     * rather than the [charCount] this layout was built from, so a layout
     * that is one recomposition stale relative to [text] still renders
     * something sane instead of throwing.
     */
    fun pageText(text: String, page: Int): String {
        if (text.isEmpty() || pageCount == 0) return ""
        val start = startOfPage(page).coerceIn(0, text.length)
        val end = endOfPage(page).coerceIn(start, text.length)
        return text.substring(start, end)
    }

    /**
     * Page containing [charOffset]. Binary search over [pageStarts] — a long
     * chapter can paginate into thousands of pages, and this runs on every
     * pager-settle callback and every TTS auto-follow tick, so a linear scan
     * would show up in profiling.
     */
    fun pageForOffset(charOffset: Int): Int {
        if (pageCount == 0) return 0
        if (charOffset <= pageStarts[0]) return 0
        var lo = 0
        var hi = pageCount - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            if (pageStarts[mid] <= charOffset) lo = mid else hi = mid - 1
        }
        return lo
    }
}
