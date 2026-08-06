package com.fullreader.app.tts

/**
 * Splits dialogue/narration text into speakable sentence units.
 *
 * A unit ends at 。！？；、 a newline or a double ellipsis, and also right
 * after a closing quote when the quote itself ends an exchange (so a voice
 * can pause between lines). A long run with no breakers is cut at the last
 * comma at or beyond [MAX_LEN] chars, or hard-cut at [HARD_CAP].
 *
 * Runs a manual char scanner rather than regex so partial paragraph chunks
 * can be fed in without losing boundaries across chunks.
 */
object SentenceSplitter {

    private const val MAX_LEN = 200
    private const val HARD_CAP = 260

    /** Offsets are relative to [text]. */
    data class Sentence(val text: String, val start: Int)

    private val closers = setOf('”', '」', '』')

    fun split(text: String): List<Sentence> {
        val out = ArrayList<Sentence>()
        val n = text.length
        var start = 0
        var i = 0
        var lastCut = -1

        fun endAt(pos: Int) {
            emit(out, text, start, pos)
            start = pos
            lastCut = -1
        }

        while (i < n) {
            val c = text[i]
            val next = text.getOrElse(i + 1) { '0' }
            when {
                c == '\n' -> endAt(i + 1)

                // Sentence-ending punctuation — unless the next char is a
                // closing quote, which should attach to this unit.
                (c == '。' || c == '！' || c == '？' || c == '；') && next !in closers -> endAt(i + 1)

                // Double ellipsis = a trailing pause; swallow both and break.
                c == '…' && next == '…' -> { endAt(i + 2); i++ }

                // Closing quote ends the exchange (pause between speakers).
                c in closers && start < i -> endAt(i + 1)

                c == '，' || c == ',' -> lastCut = i + 1
            }

            // Long-run protection: split at the last comma, or hard-cut.
            if (i - start >= HARD_CAP) {
                val cut = if (lastCut > start && i - start >= MAX_LEN) lastCut else i + 1
                emit(out, text, start, cut)
                start = cut
                lastCut = -1
            }
            i++
        }
        if (start < n) {
            emit(out, text, start, n)
        }
        return out
    }

    private fun emit(out: MutableList<Sentence>, text: String, start: Int, end: Int) {
        if (end <= start) return
        val raw = text.substring(start, end)
        var s = raw.trim()
        if (s.isEmpty()) return
        // Trimmed start offset: how far into `raw` the kept text begins.
        val lead = raw.indexOf(s)
        out.add(Sentence(s, start + lead))
    }
}
