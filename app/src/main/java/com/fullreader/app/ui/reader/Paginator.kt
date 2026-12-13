package com.fullreader.app.ui.reader

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.isSpecified
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.math.ceil

/**
 * Turns a chapter's raw text into a [PageLayout] by measuring it at the
 * real page width and walking the resulting display lines.
 *
 * This replaces the old approach of measuring with `maxWidth = Infinity`,
 * which made `lineCount` count hard-newline paragraphs instead of wrapped
 * display lines — on a typical Chinese-novel paragraph (5-8 display lines)
 * that clipped ~80% of the text off the bottom of every page. Passing the
 * real [Paginator.Params.widthPx] as `Constraints.maxWidth` is the core fix;
 * everything else here exists to make that fix affordable for
 * multi-megabyte chapters (a whole TXT with no chapter headings is one
 * "chapter") without blocking the main thread:
 *
 *  - Text is measured in ~[WINDOW_CHARS]-char windows, not all at once, so
 *    memory/CPU for one `measurer.measure()` call stays bounded regardless
 *    of chapter size.
 *  - A window boundary can land mid-paragraph or mid-line, where Compose's
 *    wrap decision for the trailing line(s) might change once more text is
 *    available. Those untrusted trailing line(s) are held back and their
 *    text is carried into the next window instead of being committed — see
 *    the `safeLineLimit` logic below.
 *  - Page breaks prefer to land on a paragraph boundary (a display line that
 *    ends on `'\n'`) rather than mid-paragraph, as long as that does not
 *    leave the page under [MIN_PAGE_FILL_RATIO] full — see `lastGoodBreak`.
 *  - The whole thing runs on [Dispatchers.Default] and checks
 *    `ensureActive()` once per window so cancelling (e.g. the user changed
 *    font size mid-pagination) stops promptly instead of racing to finish a
 *    stale layout.
 */
object Paginator {

    /** ~4000 chars per measured window: small enough to keep one `measure()` call cheap. */
    private const val WINDOW_CHARS = 4000

    /** Never break a page at a paragraph boundary if that leaves it under 60% full. */
    private const val MIN_PAGE_FILL_RATIO = 0.6f

    /** Rough fallback used by [estimatePageCount] when a [TextStyle] doesn't specify a size. */
    private const val FALLBACK_FONT_SIZE_PX = 16f

    /** Everything [paginate] needs to know about the page it is laying out for. */
    data class Params(
        val widthPx: Int,
        val heightPx: Int,
        val style: TextStyle,
        val paragraphSpacingPx: Float,
    )

    /**
     * Measures [text] at [Params.widthPx] and splits it into pages that fit
     * [Params.heightPx]. Always runs off the main thread; cooperatively
     * cancellable between windows.
     */
    suspend fun paginate(
        measurer: TextMeasurer,
        text: String,
        params: Params,
    ): PageLayout = withContext(Dispatchers.Default) {
        if (text.isEmpty()) return@withContext PageLayout(IntArray(0), 0)

        val widthConstraint = params.widthPx.coerceAtLeast(0)
        val pageStarts = ArrayList<Int>()
        pageStarts.add(0)

        var pageStartOffset = 0
        var accumulated = 0f
        // Offset + accumulated-height-at-that-offset of the most recent
        // paragraph-ending line seen in the current (not yet committed) page.
        var lastGoodBreak: Pair<Int, Float>? = null

        var cursor = 0
        while (cursor < text.length) {
            ensureActive()

            val windowEnd = (cursor + WINDOW_CHARS).coerceAtMost(text.length)
            val windowText = text.substring(cursor, windowEnd)
            val isLastWindow = windowEnd == text.length

            val layout = measurer.measure(
                AnnotatedString(windowText),
                params.style,
                overflow = TextOverflow.Clip,
                softWrap = true,
                maxLines = Int.MAX_VALUE,
                constraints = Constraints(maxWidth = widthConstraint),
            )
            val lineCount = layout.lineCount
            if (lineCount == 0) {
                // Nothing measurable in this window (shouldn't happen for
                // non-empty windowText, but never loop forever on it).
                cursor = windowEnd
                continue
            }

            // How many of this window's lines are safe to commit now. A
            // trailing line that isn't followed by a '\n' inside this window
            // might wrap differently once the next window's text is
            // available, so hold it back and let it be re-measured as the
            // start of the next window.
            var safeLineLimit = lineCount
            if (!isLastWindow) {
                val lastNewline = windowText.lastIndexOf('\n')
                safeLineLimit = if (lastNewline >= 0) {
                    val safeEnd = lastNewline + 1
                    var k = lineCount
                    while (k > 0 && layout.getLineEnd(k - 1) > safeEnd) k--
                    k
                } else if (lineCount > 1) {
                    lineCount - 1
                } else {
                    // A single unbroken line spans the whole window (e.g. no
                    // wrap opportunity at all) - commit it anyway so the
                    // cursor still advances.
                    lineCount
                }
                if (safeLineLimit <= 0) safeLineLimit = 1
            }

            for (i in 0 until safeLineLimit) {
                val lineStartAbs = cursor + layout.getLineStart(i)
                val lineEndAbs = cursor + layout.getLineEnd(i)
                val lineHeight = layout.getLineBottom(i) - layout.getLineTop(i)
                val isParagraphEnd = lineEndAbs == text.length ||
                    (lineEndAbs > 0 && lineEndAbs <= text.length && text[lineEndAbs - 1] == '\n')
                val extra = if (isParagraphEnd) params.paragraphSpacingPx else 0f
                val total = lineHeight + extra

                if (accumulated > 0f && accumulated + total > params.heightPx) {
                    val bp = lastGoodBreak
                    val newStart: Int
                    val newAccumulated: Float
                    if (bp != null && bp.second >= params.heightPx * MIN_PAGE_FILL_RATIO && bp.first > pageStartOffset) {
                        newStart = bp.first
                        newAccumulated = accumulated - bp.second
                    } else {
                        newStart = lineStartAbs
                        newAccumulated = 0f
                    }
                    if (newStart > pageStartOffset) {
                        pageStarts.add(newStart)
                        pageStartOffset = newStart
                        accumulated = newAccumulated
                        lastGoodBreak = null
                    }
                }

                accumulated += total
                if (isParagraphEnd) lastGoodBreak = lineEndAbs to accumulated
            }

            val newCursor = cursor + layout.getLineEnd(safeLineLimit - 1)
            // Zero-progress guard: always advance at least one char so a
            // pathological window (e.g. one huge unbreakable token) can
            // never spin forever on the same cursor position.
            cursor = if (newCursor > cursor) newCursor else cursor + 1
        }

        PageLayout(pageStarts.toIntArray(), text.length)
    }

    /**
     * Cheap, synchronous, approximate page-count guess for progress UI
     * (e.g. a "measuring… ~N pages" label) while the real [paginate] run is
     * still in flight. Deliberately not precise: it has no [androidx.compose.ui.unit.Density]
     * to convert [TextStyle] sp values to px, and assumes roughly square
     * CJK glyphs, so it is only ever used as a placeholder.
     */
    fun estimatePageCount(charCount: Int, params: Params): Int {
        if (charCount <= 0) return 0
        val fontSizePx = if (params.style.fontSize.isSpecified) {
            params.style.fontSize.value
        } else {
            FALLBACK_FONT_SIZE_PX
        }
        val lineHeightPx = (
            if (params.style.lineHeight.isSpecified) {
                params.style.lineHeight.value
            } else {
                fontSizePx * 1.4f
            }
        ).coerceAtLeast(1f)
        val charWidthPx = fontSizePx.coerceAtLeast(1f)

        val charsPerLine = (params.widthPx / charWidthPx).toInt().coerceAtLeast(1)
        val linesPerPage = (params.heightPx / (lineHeightPx + params.paragraphSpacingPx / 4f)).toInt().coerceAtLeast(1)
        val charsPerPage = (charsPerLine * linesPerPage).coerceAtLeast(1)

        return ceil(charCount.toDouble() / charsPerPage).toInt().coerceAtLeast(1)
    }
}
