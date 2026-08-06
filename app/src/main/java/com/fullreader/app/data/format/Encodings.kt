package com.fullreader.app.data.format

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

/**
 * Text-file encoding detection for legacy Chinese web-novel TXT files,
 * which are commonly GBK, GB18030, UTF-8 (with/without BOM) or UTF-16.
 */
object Encodings {

    const val UTF8 = "UTF-8"
    const val GB18030 = "GB18030" // superset of GBK/GB2312
    const val UTF16LE = "UTF-16LE"
    const val UTF16BE = "UTF-16BE"

    /** Decode raw bytes to a readable string, choosing the best candidate. */
    fun decode(bytes: ByteArray): String {
        val charset = detect(bytes)
        val out = decodeStrict(bytes, Charset.forName(charset))
        return out ?: String(bytes, Charsets.UTF_8) // last-resort lossy fallback
    }

    /**
     * Pick an encoding. Strategy: BOM > strict UTF-8 > UTF-16 heuristic > GB18030.
     * GB18030 is the universal Chinese superset and rarely produces garbage for
     * CJK content, so it is the safe default for GBK-encoded novels.
     */
    fun detect(bytes: ByteArray): String {
        if (bytes.size < 4) {
            return if (looksLikeGbk(bytes)) GB18030 else UTF8
        }
        // BOM checks
        if (bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) return UTF8
        if (bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) return UTF16BE
        if (bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) return UTF16LE

        // Strict UTF-8 decode of a large sample
        val sampleSize = minOf(bytes.size, 256 * 1024)
        if (isValidUtf8(bytes, 0, sampleSize)) return UTF8

        // UTF-16 heuristic: many zero bytes alternating with printable chars
        val zeroRatio = countZeros(bytes, 0, minOf(bytes.size, 8192)).toDouble() / minOf(bytes.size, 8192)
        if (zeroRatio > 0.3) {
            val isLE = bytes.size >= 4 && bytes[0] != 0.toByte() && bytes[1] == 0.toByte()
            return if (isLE) UTF16LE else UTF16BE
        }

        return if (looksLikeGbk(bytes)) GB18030 else UTF8
    }

    fun decodeStrict(bytes: ByteArray, charset: Charset): String? = try {
        val decoder = charset.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        decoder.decode(ByteBuffer.wrap(bytes)).toString()
    } catch (_: CharacterCodingException) {
        null
    }

    private fun isValidUtf8(b: ByteArray, start: Int, end: Int): Boolean {
        var i = start
        while (i < end) {
            val c = b[i].toInt() and 0xFF
            i++
            if (c < 0x80) continue
            val extra = when {
                c in 0xC2..0xDF -> 1
                c in 0xE0..0xEF -> 2
                c in 0xF0..0xF4 -> 3
                else -> return false
            }
            if (i + extra > end) return false
            repeat(extra) {
                val n = b[i].toInt() and 0xFF
                if (n !in 0x80..0xBF) return false
                i++
            }
            if (extra == 2 && c == 0xE0.toInt() && (b[i - 2].toInt() and 0xFF) < 0xA0) return false
            if (extra == 3 && c == 0xED.toInt() && (b[i - 3].toInt() and 0xFF) >= 0xA0) return false
        }
        return true
    }

    private fun countZeros(b: ByteArray, start: Int, end: Int): Int {
        var n = 0
        for (i in start until end) if (b[i] == 0.toByte()) n++
        return n
    }

    private fun looksLikeGbk(b: ByteArray): Boolean {
        // CJK in GBK is 0x81..0xFE lead bytes; UTF-8 CJK is 3-byte sequences.
        // If strict UTF-8 already failed and lead bytes dominate, it's GBK.
        if (b.size < 8) return false
        var lead = 0
        val n = minOf(b.size, 4096)
        for (i in 0 until n) {
            val v = b[i].toInt() and 0xFF
            if (v in 0x81..0xFE) lead++
        }
        return lead.toDouble() / n > 0.25
    }
}
