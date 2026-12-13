package com.fullreader.app.data.format

import com.fullreader.app.data.books.BookChapter
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode
import java.io.InputStream

/**
 * Pure-Kotlin MOBI / AZW3 parser. Open source, no external dependencies.
 *
 * Handles:
 *  - Palm Database (PDB) container
 *  - MOBI header + EXTH metadata + cover extraction
 *  - PalmDOC "LZ77" text decompression (compression = 2, used by MOBI6 & KF8)
 *  - HUFF/CDIC Huffman decompression (compression = 17480)
 *  - MOBI6 "Mobipocket HTML" and KF8 HTML → plain text
 *  - Chapter detection (htmlToText → [Chapterizer])
 *
 * Spec references:
 *  - https://wiki.mobileread.com/wiki/MOBI
 *  - Field offsets verified against KindleUnpack's mobi_header.py.
 *  - Huffman decoder transcribed from Calibre's huffcdic.py (GPLv3, Kovid Goyal).
 */
class MobiParser {

    class MobiException(message: String) : Exception(message)

    /** A PalmDOC opcode may legally continue in the next PDB record. */
    private class PalmDocRecordBoundaryException : Exception()

    fun parse(input: InputStream, fileName: String): ParsedBook {
        val data = input.readBytes()

        // ---- Palm Database header -------------------------------------------
        val numRecords = readU16(data, 0x4C)
        require(numRecords in 1..5000) { "Not a Palm database: bad record count" }

        val recordOffsets = ArrayList<Int>(numRecords)
        var recordBase = 0x4E
        for (i in 0 until numRecords) {
            recordOffsets.add(readU32(data, recordBase))
            recordBase += 8
        }
        val recordEnds = ArrayList<Int>(numRecords)
        for (i in 0 until numRecords) {
            val end = if (i + 1 < numRecords) recordOffsets[i + 1] else data.size
            recordEnds.add(end)
        }
        if (recordOffsets.indices.any { index ->
                recordOffsets[index] !in 0..data.size || recordEnds[index] !in recordOffsets[index]..data.size
            }
        ) {
            throw MobiException("MOBI 记录目录无效")
        }

        val rec0Start = recordOffsets[0]
        val rec0End = recordEnds[0]

        // ---- PalmDOC header (16 bytes at record0 + 0) ----------------------
        val compression = readU16(data, rec0Start + 0)
        val textLength = readU32(data, rec0Start + 4)
        val textRecordCount = readU16(data, rec0Start + 8)
        val recordSize = readU16(data, rec0Start + 0x0A)
        val encryptionType = readU16(data, rec0Start + 0x0C)

        if (encryptionType != 0) {
            throw MobiException("此 MOBI 文件已加密(DRM)，无法读取")
        }

        // ---- MOBI header (starts with "MOBI" at record0 + 0x10) ------------
        require(readU32(data, rec0Start + 0x10) == 0x4D4F4249.toInt()) { "Missing MOBI magic" }
        val mobiBase = rec0Start + 0x10
        val mobiHeaderLen = readU32(data, mobiBase + 4)
        val mobiType = readU32(data, mobiBase + 8)
        val textEncoding = readU32(data, mobiBase + 0x0C)
        val fullNameOffset = readU32(data, mobiBase + 0x44)
        val fullNameLength = readU32(data, mobiBase + 0x48)
        val locale = readU32(data, mobiBase + 0x4C)
        val firstImageIndex = readU32(data, mobiBase + 0x5C)
        val huffRecordOffset = readU32(data, mobiBase + 0x60)
        val huffRecordCount = readU32(data, mobiBase + 0x64)
        val exthFlags = readU32(data, mobiBase + 0x70)
        // Each text record may carry trailing index/overlap metadata. The
        // bitmap lives late in the MOBI header and is absent from older files.
        val extraDataFlags = if (mobiHeaderLen >= EXTRA_DATA_FLAGS_OFFSET + Int.SIZE_BYTES &&
            mobiBase + EXTRA_DATA_FLAGS_OFFSET + Int.SIZE_BYTES <= rec0End
        ) readU32(data, mobiBase + EXTRA_DATA_FLAGS_OFFSET) else 0

        // ---- EXTH metadata --------------------------------------------------
        val exth = mutableMapOf<Int, MutableList<ByteArray>>()
        if ((exthFlags and 0x40) != 0 && mobiHeaderLen > 0) {
            val exthBase = rec0Start + 0x10 + mobiHeaderLen
            if (readU32(data, exthBase) == 0x45585448.toInt()) { // "EXTH"
                val count = readU32(data, exthBase + 8)
                var p = exthBase + 12
                repeat(count) {
                    if (p + 8 > rec0End) return@repeat
                    val type = readU32(data, p)
                    val len = readU32(data, p + 4)
                    val payload = data.copyOfRange(p + 8, minOf(p + len, rec0End))
                    exth.getOrPut(type) { mutableListOf() }.add(payload)
                    p += len
                }
            }
        }

        // ---- Title & metadata ----------------------------------------------
        val title = readFullName(data, rec0Start, fullNameOffset, fullNameLength)
            ?.takeIf { it.isNotBlank() }
            ?: exth[503]?.firstOrNull()?.toString(Charsets.UTF_8)?.takeIf { it.isNotBlank() }
            ?: fileName.removeSuffix(".mobi").removeSuffix(".azw3")
        val author = exth[100]?.firstOrNull()?.toString(Charsets.UTF_8) ?: ""
        val description = exth[103]?.firstOrNull()?.toString(Charsets.UTF_8) ?: ""
        val language = localeToLanguage(locale)

        // ---- Cover image ----------------------------------------------------
        var coverBytes: ByteArray? = null
        val coverOffsets = listOfNotNull(exth[201]?.firstOrNull(), exth[121]?.firstOrNull())
        for (candidate in coverOffsets) {
            coverBytes = extractCover(data, recordOffsets, recordEnds, readU32(candidate, 0)) ?: continue
            break
        }

        // ---- Decompress text ------------------------------------------------
        val availableTextRecords = numRecords - 1
        if (textRecordCount !in 1..availableTextRecords) {
            throw MobiException("MOBI 正文记录数量无效: $textRecordCount")
        }
        val textRecords = ArrayList<ByteArray>(textRecordCount)
        for (recordIndex in 1..textRecordCount) {
            val start = recordOffsets[recordIndex]
            val end = recordEnds[recordIndex]
            if (start !in 0..data.size || end !in start..data.size) {
                throw MobiException("MOBI 正文记录范围无效")
            }
            val record = data.copyOfRange(start, end)
            textRecords.add(removeTrailingExtraData(record, extraDataFlags))
        }
        if (textRecords.isEmpty()) throw MobiException("MOBI 文件缺少正文记录")

        val rawText: ByteArray = when (compression) {
            1 -> textRecords.reduce { a, b -> a + b }
            2 -> palmDocLz77(textRecords, decompressedLimit(textLength))
            17480 -> huffmanDecompress(
                data, recordOffsets, recordEnds,
                huffRecordOffset.toInt(), huffRecordCount.toInt(), textRecords
            )
            else -> throw MobiException("不支持的 MOBI 压缩方式: $compression")
        }

        val stripped = stripMarkers(rawText)
        val cleaned = cleanCjkSpaces(
            when (textEncoding) {
                1252 -> String(stripped, Charsets.ISO_8859_1)
                65002 -> String(stripped, Charsets.UTF_16BE)
                else -> String(stripped, Charsets.UTF_8)
            }
        )

        val text = mobiHtmlToText(cleaned)
        val chapters = Chapterizer.chapterize(text)
        val chapterList = when {
            chapters.isEmpty() -> listOf(BookChapter(0, "正文", 0L, text.length))
            chapters.first().charOffset > 0 -> buildList {
                add(BookChapter(0, "正文", 0L, chapters.first().charOffset.toInt()))
                chapters.forEachIndexed { index, chapter -> add(chapter.copy(index = index + 1)) }
            }
            else -> chapters
        }

        return ParsedBook(
            title = title,
            author = author,
            language = language,
            description = description,
            text = text,
            chapters = chapterList,
            coverBytes = coverBytes,
            formatName = if (mobiType == 0x4445) "AZW3" else "MOBI",
        )
    }

    // ------------------------------------------------------------------
    // PalmDOC "LZ77" decompression (compression = 2)
    // ------------------------------------------------------------------
    private fun palmDocLz77(records: List<ByteArray>, outputLimit: Int): ByteArray {
        // Most producers reset PalmDOC at each PDB record. Older generators
        // can split a two-byte opcode or a raw run across the record boundary,
        // so retain a bounded continuous-stream fallback for those books.
        try {
            val out = BoundedByteBuffer(outputLimit)
            for (record in records) {
                out.write(palmDocLz77Record(record, outputLimit - out.size))
            }
            return out.toByteArray()
        } catch (_: PalmDocRecordBoundaryException) {
            // Fall through to one bounded continuous stream.
        }

        val streamSize = records.sumOf { it.size.toLong() }
        if (streamSize > Int.MAX_VALUE) throw MobiException("MOBI 压缩正文过大")
        val stream = ByteArray(streamSize.toInt())
        var offset = 0
        for (record in records) {
            record.copyInto(stream, offset)
            offset += record.size
        }
        return palmDocLz77Record(stream, outputLimit)
    }

    /** PalmDOC restarts its LZ dictionary for every PDB text record. */
    private fun palmDocLz77Record(record: ByteArray, outputLimit: Int): ByteArray {
        val out = BoundedByteBuffer(outputLimit, record.size * 2)
        var i = 0
        while (i < record.size) {
            val b = record[i++].toInt() and 0xFF
            when {
                // space + printable: <0xC0 + 0x80 pair> encodes " " + (b ^ 0x80)
                b >= 0xC0 -> {
                    out.write(0x20)
                    out.write(b xor 0x80)
                }
                // 2-byte LZ77 copy
                b >= 0x80 -> {
                    if (i >= record.size) throw PalmDocRecordBoundaryException()
                    val next = record[i++].toInt() and 0xFF
                    val combined = (b shl 8) or next
                    val distance = (combined ushr 3) and 0x7FF
                    val length = (next and 0x07) + 3
                    if (distance == 0) {
                        repeat(length) {
                            out.write(0)
                        }
                    } else {
                        if (distance > out.size) throw MobiException("PalmDOC 回引距离无效")
                        repeat(length) {
                            // The source moves with the growing output, which makes
                            // overlapping backreferences work without copying history.
                            out.write(out[out.size - distance])
                        }
                    }
                }
                // literal
                b >= 0x09 -> out.write(b)
                // copy `b` raw bytes verbatim from stream
                b >= 0x01 -> {
                    if (i + b > record.size) throw PalmDocRecordBoundaryException()
                    repeat(b) { byteOffset -> out.write(record[i + byteOffset].toInt() and 0xFF) }
                    i += b
                }
                else -> out.write(0)
            }
        }
        return out.toByteArray()
    }

    /**
     * MOBI stores optional per-record trailing data in reverse order. Bits 1–15
     * identify variable-length entries and bit 0 encodes an overlap payload.
     * This is deliberately applied before decompression, once per record.
     */
    private fun removeTrailingExtraData(record: ByteArray, flags: Int): ByteArray {
        if (flags == 0 || record.isEmpty()) return record
        var trailingSize = 0
        // The overlap payload is physically last, so remove it before walking
        // the reverse variable-length entries selected by bits 1–15.
        if ((flags and 1) != 0) {
            val overlapSize = (record.last().toInt() and 0x03) + 1
            trailingSize += overlapSize
        }
        for (bit in 1..15) {
            if ((flags and (1 shl bit)) == 0) continue
            do {
                if (trailingSize >= record.size) throw MobiException("MOBI 记录尾部数据无效")
                trailingSize++
            } while ((record[record.size - trailingSize].toInt() and 0x80) != 0)
        }
        if (trailingSize > record.size) throw MobiException("MOBI 记录尾部数据无效")
        return record.copyOf(record.size - trailingSize)
    }

    private fun decompressedLimit(declaredTextLength: Int): Int {
        val expected = declaredTextLength.toLong().coerceAtLeast(1L)
        val tolerated = maxOf(expected * 2, expected + MIN_DECOMPRESSED_SLACK)
        return minOf(tolerated, MAX_DECOMPRESSED_TEXT_BYTES.toLong()).toInt()
    }

    /** Growable output with O(1) history reads for PalmDOC backreferences. */
    private class BoundedByteBuffer(private val limit: Int, initialCapacity: Int = 32) {
        private var bytes = ByteArray(minOf(limit.coerceAtLeast(1), initialCapacity.coerceAtLeast(1)))
        var size = 0
            private set

        operator fun get(index: Int): Int = bytes[index].toInt() and 0xFF

        fun write(value: Int) {
            if (size >= limit) throw MobiException("MOBI 正文超过可读取大小")
            ensureCapacity(size + 1)
            bytes[size++] = value.toByte()
        }

        fun write(other: ByteArray) {
            if (other.size > limit - size) throw MobiException("MOBI 正文超过可读取大小")
            ensureCapacity(size + other.size)
            other.copyInto(bytes, size)
            size += other.size
        }

        fun toByteArray(): ByteArray = bytes.copyOf(size)

        private fun ensureCapacity(required: Int) {
            if (required <= bytes.size) return
            val doubled = bytes.size.toLong() * 2
            val capacity = minOf(limit.toLong(), maxOf(required.toLong(), doubled)).toInt()
            bytes = bytes.copyOf(capacity)
        }
    }

    // ------------------------------------------------------------------
    // HUFF/CDIC Huffman decompression (compression = 17480)
    // Transcribed 1:1 from Calibre's huffcdic.py (GPLv3, Kovid Goyal).
    // ------------------------------------------------------------------
    private class HuffDecoder {
        val dict1 = Array(256) { Triple(0, false, 0L) } // (codeLen, terminal, maxCode)
        val mincode = LongArray(33)
        val maxcode = LongArray(33)
        val dictionary = ArrayList<Pair<ByteArray, Boolean>?>()

        fun loadHuff(huff: ByteArray) {
            var p = 0
            for (i in 0 until 256) {
                val v = readU32(huff, p).toLong() and 0xFFFFFFFFL
                p += 4
                val codeLen = (v and 0x1F).toInt()
                val term = (v and 0x80L) != 0L
                val maxCode = ((((v ushr 8) + 1) shl (32 - codeLen)) - 1) and 0xFFFFFFFFL
                dict1[i] = Triple(codeLen, term, maxCode)
            }
            val d2 = LongArray(64)
            for (i in 0 until 64) {
                d2[i] = readU32(huff, p).toLong() and 0xFFFFFFFFL
                p += 4
            }
            mincode[0] = 0
            maxcode[0] = 0
            for (len in 1..32) {
                val shift = 32 - len
                mincode[len] = (d2[(len - 1) * 2] shl shift) and 0xFFFFFFFFL
                maxcode[len] = ((((d2[(len - 1) * 2 + 1] + 1) shl shift) - 1) and 0xFFFFFFFFL)
            }
        }

        fun loadCdic(cdic: ByteArray) {
            val phrases = readU32(cdic, 8).toInt()
            val bits = readU32(cdic, 12).toInt()
            val available = phrases - dictionary.size
            val n = minOf(1 shl bits, available)
            val offsets = IntArray(n)
            var p = 16
            for (i in 0 until n) {
                offsets[i] = readU16(cdic, p)
                p += 2
            }
            for (off in offsets) {
                val blen = readU16(cdic, 16 + off)
                val slice = cdic.copyOfRange(18 + off, 18 + off + (blen and 0x7FFF))
                dictionary.add(Pair(slice, (blen and 0x8000) != 0))
            }
        }

        fun unpack(data: ByteArray): ByteArray {
            val padded = data + byteArrayOf(0, 0, 0, 0, 0, 0, 0, 0)
            var pos = 0
            var x = 0L
            var n = 0
            val bitsLeftLeft = data.size * 8
            val out = java.io.ByteArrayOutputStream()

            fun read64(at: Int): Long {
                var v = 0L
                for (k in 0 until 8) v = (v shl 8) or (padded[at + k].toLong() and 0xFF)
                return v
            }

            x = read64(pos)
            n = 32
            var loops = 0
            while (true) {
                if (++loops > data.size * 4 + 64) break // safety valve
                if (n <= 0) {
                    pos += 4
                    x = read64(pos)
                    n += 32
                }
                val code = (x ushr n) and 0xFFFFFFFFL
                val entry = dict1[(code ushr 24).toInt()]
                var codeLen = entry.first
                var term = entry.second
                var maxCode = entry.third
                if (!term) {
                    while (code < mincode[codeLen]) codeLen += 1
                    maxCode = maxcode[codeLen]
                }
                n -= codeLen
                var remaining = bitsLeftLeft
                remaining -= codeLen
                if (remaining < 0) break
                val r = ((maxCode - code) ushr (32 - codeLen)).toInt()
                val item = dictionary[r] ?: continue
                var slice = item.first
                var flag = item.second
                if (!flag) {
                    dictionary[r] = null
                    slice = unpack(slice)
                    dictionary[r] = Pair(slice, true)
                }
                out.write(slice)
            }
            return out.toByteArray()
        }
    }

    private fun huffmanDecompress(
        data: ByteArray,
        recordOffsets: List<Int>,
        recordEnds: List<Int>,
        huffOffset: Int,
        huffCount: Int,
        textRecords: List<ByteArray>
    ): ByteArray {
        if (huffOffset <= 0 || huffCount <= 0) throw MobiException("HUFF/CDIC 压缩缺少字典")
        val decoder = HuffDecoder()
        val huffRecords = ArrayList<ByteArray>()
        for (i in 0 until huffCount) {
            val idx = huffOffset + i
            if (idx >= recordOffsets.size) break
            huffRecords.add(data.copyOfRange(recordOffsets[idx], recordEnds[idx]))
        }
        if (huffRecords.isEmpty()) throw MobiException("HUFF 记录为空")
        decoder.loadHuff(huffRecords[0])
        for (cdic in huffRecords.drop(1)) decoder.loadCdic(cdic)

        val out = java.io.ByteArrayOutputStream()
        for (rec in textRecords) {
            out.write(decoder.unpack(rec))
        }
        return out.toByteArray()
    }

    // ------------------------------------------------------------------
    // HTML → text
    // ------------------------------------------------------------------
    private fun mobiHtmlToText(html: String): String {
        if (!html.contains('<')) return cleanCjkSpaces(html)
        val doc = Jsoup.parse(html)
        doc.select("script,style,head,noscript").remove()
        // Drop the table of contents (rows contain <a filepos=...> chapter links)
        doc.select("table:has(a[filepos])").remove()
        val sb = StringBuilder()
        walk(doc.body() ?: return cleanCjkSpaces(html), sb)
        return cleanCjkSpaces(sb.toString())
    }

    companion object HtmlWalker {
        private const val EXTRA_DATA_FLAGS_OFFSET = 0xE0
        private const val MIN_DECOMPRESSED_SLACK = 64 * 1024L
        private const val MAX_DECOMPRESSED_TEXT_BYTES = 128 * 1024 * 1024

        val blockTags = setOf(
            "p", "div", "h1", "h2", "h3", "h4", "h5", "h6",
            "li", "section", "blockquote", "article", "td", "th", "tr", "figcaption"
        )

        /**
         * Flatten a jsoup element tree into plain text. A block element that
         * contains no other block element ("leaf block") emits its inline
         * content plus a newline; nested blocks are descended into. This never
         * appends the same text twice (unlike naively appending node.text()
         * AND recursing).
         */
        fun walk(node: org.jsoup.nodes.Node, sb: StringBuilder) {
            when (node) {
                is TextNode -> sb.append(node.text())
                is Element -> when {
                    node.tagName() == "br" || node.tagName() == "mbp:pagebreak" -> sb.append('\n')
                    node.tagName() in blockTags -> {
                        if (node.children().any { it.tagName() in blockTags }) {
                            node.childNodes().forEach { walk(it, sb) }
                        } else {
                            appendInline(node, sb)
                            sb.append('\n')
                        }
                    }
                    else -> node.childNodes().forEach { walk(it, sb) }
                }
            }
        }

        private fun appendInline(node: org.jsoup.nodes.Node, sb: StringBuilder) {
            when (node) {
                is TextNode -> sb.append(node.text())
                is Element -> when {
                    node.tagName() == "br" || node.tagName() == "mbp:pagebreak" -> sb.append('\n')
                    else -> node.childNodes().forEach { appendInline(it, sb) }
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    /** Strip the multibyte control markers embedded in MOBI text. */
    private fun stripMarkers(input: ByteArray): ByteArray {
        val markers = listOf(
            byteArrayOf(0xE8.toByte(), 0x99.toByte(), 0x86.toByte()), // start of chapter -> newline
            byteArrayOf(0xE8.toByte(), 0x98.toByte(), 0xB0.toByte()), // start of text
            byteArrayOf(0xE8.toByte(), 0x98.toByte(), 0xAD.toByte()), // end of text
            byteArrayOf(0xE8.toByte(), 0x99.toByte(), 0x87.toByte()), // end of chapter
            byteArrayOf(0xE8.toByte(), 0x99.toByte(), 0x84.toByte()), // end of section
            byteArrayOf(0xE8.toByte(), 0x99.toByte(), 0x88.toByte()), // start of footnote
            byteArrayOf(0xE8.toByte(), 0x99.toByte(), 0x89.toByte()), // end of footnote
            byteArrayOf(0xE8.toByte(), 0x99.toByte(), 0x8A.toByte()), // end of note
            byteArrayOf(0xE8.toByte(), 0x99.toByte(), 0x8B.toByte()), // start of note
            byteArrayOf(0xE8.toByte(), 0x99.toByte(), 0x8C.toByte()), // start of sidebar
            byteArrayOf(0xE8.toByte(), 0x99.toByte(), 0x8D.toByte()), // end of sidebar
            byteArrayOf(0xE8.toByte(), 0x99.toByte(), 0x8E.toByte()), // start of image
            byteArrayOf(0xE8.toByte(), 0x99.toByte(), 0x8F.toByte()), // end of image
            byteArrayOf(0xE8.toByte(), 0x9F.toByte(), 0xB4.toByte()), // start of non-unicode block
            byteArrayOf(0xE8.toByte(), 0x9F.toByte(), 0xB5.toByte()), // end of non-unicode block
            byteArrayOf(0xE8.toByte(), 0xA2.toByte(), 0xB0.toByte()), // start of table
            byteArrayOf(0xE8.toByte(), 0xA2.toByte(), 0xB1.toByte()), // end of table
        )
        val out = java.io.ByteArrayOutputStream(input.size)
        var i = 0
        val n = input.size
        while (i < n) {
            val b = input[i].toInt() and 0xFF
            if (b <= 0x03 && b != 0x0A && b != 0x0D) { i++; continue } // control bytes
            var matched = false
            if (b == 0xE8 && i + 2 < n) {
                for ((mi, marker) in markers.withIndex()) {
                    if (input[i] == marker[0] && input[i + 1] == marker[1] && input[i + 2] == marker[2]) {
                        if (mi == 0) out.write('\n'.code) // start of chapter → newline
                        i += 3
                        matched = true
                        break
                    }
                }
            }
            if (!matched) {
                out.write(b)
                i++
            }
        }
        return out.toByteArray()
    }

    private fun readFullName(data: ByteArray, rec0Start: Int, offset: Int, length: Int): String? {
        if (length <= 0 || offset <= 0) return null
        val start = rec0Start + offset
        if (start + length > data.size) return null
        val bytes = data.copyOfRange(start, start + length)
        // MOBI producers store the title as ASCII/UTF-8 or UTF-16BE.
        // UTF-8 must win for ASCII strings (UTF-16BE would also "decode" them
        // into CJK garbage), so look for NUL bytes to decide.
        val hasNul = bytes.any { it == 0.toByte() }
        return if (hasNul) Encodings.decodeStrict(bytes, Charsets.UTF_16BE)
        else Encodings.decodeStrict(bytes, Charsets.UTF_8)
    }

    private fun extractCover(
        data: ByteArray,
        recordOffsets: List<Int>,
        recordEnds: List<Int>,
        coverOffset: Int
    ): ByteArray? {
        for (i in recordOffsets.indices) {
            val start = recordOffsets[i]
            val end = recordEnds[i]
            if (coverOffset in start until end) {
                val bytes = data.copyOfRange(start, end)
                return bytes.takeIf { looksLikeImage(bytes) }
            }
        }
        return null
    }

    private fun looksLikeImage(b: ByteArray): Boolean {
        if (b.size < 12) return false
        val magic = b[0].toInt() and 0xFF
        return when {
            magic == 0xFF && (b[1].toInt() and 0xFF) == 0xD8 -> true        // JPEG
            b[0] == 0x89.toByte() && b[1] == 0x50.toByte() -> true          // PNG
            magic == 0x47 && (b[1].toInt() and 0xFF) == 0x49 -> true        // GIF
            else -> false
        }
    }

    private fun localeToLanguage(locale: Int): String {
        // Low 16 bits: 0x0409 en-US, 0x0804 zh-CN, 0x0404 zh-TW, 0x0C04 zh-HK
        val code = locale and 0xFFFF
        return when (code) {
            0x0404 -> "zh-TW"
            0x0804 -> "zh-CN"
            0x0C04 -> "zh-HK"
            0x0411 -> "ja-JP"
            0x0412 -> "ko-KR"
            else -> if (locale == 0) "zh-CN" else "en-US"
        }
    }

    private fun cleanCjkSpaces(text: String): String =
        text.replace(Regex("([\\u4e00-\\u9fff\\u3000-\\u303f])\\s([\\u4e00-\\u9fff\\u3000-\\u303f])"), "$1$2")
}

// File-private big-endian readers. Top-level (not members) so the nested
// [MobiParser.HuffDecoder] class can use them too.
private fun readU16(d: ByteArray, off: Int): Int =
    if (off + 1 < d.size) ((d[off].toInt() and 0xFF) shl 8) or (d[off + 1].toInt() and 0xFF) else 0

private fun readU32(d: ByteArray, off: Int): Int =
    if (off + 3 < d.size)
        ((d[off].toInt() and 0xFF) shl 24) or ((d[off + 1].toInt() and 0xFF) shl 16) or
            ((d[off + 2].toInt() and 0xFF) shl 8) or (d[off + 3].toInt() and 0xFF)
    else 0
