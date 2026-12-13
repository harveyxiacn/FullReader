package com.fullreader.app.ui.reader

/**
 * The chapter text as it is laid out and drawn, plus the mapping back to the
 * book's own character offsets.
 *
 * First-line indent is applied by inserting real ideographic spaces at
 * paragraph starts rather than by styling, because pagination, rendering, the
 * reading-aloud highlight, bookmarks and saved progress must all agree on where
 * a character is. Styling with `TextIndent` would only indent the first line of
 * whichever block Compose happens to measure, and would silently disagree with
 * the paginator's measurement; inserting characters keeps exactly one text for
 * every consumer. It is also how the source TXT files themselves are usually
 * written, so indented books stay indented once and only once.
 *
 * [insertions] holds the display offsets at which two characters were inserted,
 * in ascending order, which is all that is needed to convert either way.
 */
class DisplayText(
    val text: String,
    private val insertions: IntArray,
) {
    /**
     * Display offset -> offset in the original chapter text.
     *
     * An offset can land *inside* an inserted indent — a page that breaks on a
     * paragraph boundary starts exactly there — and those characters correspond
     * to no source character at all. They resolve to the first real character of
     * their paragraph, so a saved position can never creep backwards a couple of
     * characters on every page turn.
     */
    fun toSource(displayOffset: Int): Int {
        if (insertions.isEmpty()) return displayOffset.coerceAtLeast(0)
        val target = displayOffset.coerceIn(0, text.length)
        // Number of indents lying entirely before `target`.
        var lo = 0
        var hi = insertions.size
        while (lo < hi) {
            val mid = (lo + hi) / 2
            if (insertions[mid] + INDENT.length <= target) lo = mid + 1 else hi = mid
        }
        if (lo < insertions.size && insertions[lo] < target) {
            // Partway through indent `lo`: snap to its paragraph's first char.
            return insertions[lo] - lo * INDENT.length
        }
        return (target - lo * INDENT.length).coerceAtLeast(0)
    }

    /** Original chapter offset -> offset in [text]. */
    fun toDisplay(sourceOffset: Int): Int {
        if (insertions.isEmpty()) return sourceOffset
        // `insertions[i] - i * INDENT.length` is the insertion point expressed
        // in source space, and it rises monotonically, so the number of
        // insertions at or before the target is a binary search.
        var lo = 0
        var hi = insertions.size
        while (lo < hi) {
            val mid = (lo + hi) / 2
            if (insertions[mid] - mid * INDENT.length <= sourceOffset) lo = mid + 1 else hi = mid
        }
        return (sourceOffset + lo * INDENT.length).coerceIn(0, text.length)
    }

    companion object {
        /** Two ideographic spaces — the conventional Chinese paragraph indent. */
        const val INDENT = "　　"

        /** Identity mapping, for when indenting is off. */
        fun passthrough(text: String): DisplayText = DisplayText(text, IntArray(0))

        /**
         * Indent every paragraph that does not already begin with whitespace,
         * so a file that already carries its own indentation is left alone
         * instead of being pushed twice as far in.
         */
        fun indented(text: String): DisplayText {
            if (text.isEmpty()) return passthrough(text)
            val sb = StringBuilder(text.length + 64)
            val marks = ArrayList<Int>()
            var i = 0
            var atParagraphStart = true
            while (i < text.length) {
                val c = text[i]
                if (atParagraphStart && !c.isWhitespace()) {
                    marks.add(sb.length)
                    sb.append(INDENT)
                }
                sb.append(c)
                atParagraphStart = c == '\n'
                i++
            }
            return DisplayText(sb.toString(), marks.toIntArray())
        }

        fun of(text: String, indent: Boolean): DisplayText =
            if (indent) indented(text) else passthrough(text)
    }
}
