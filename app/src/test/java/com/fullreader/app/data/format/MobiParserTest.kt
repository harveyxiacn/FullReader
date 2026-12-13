package com.fullreader.app.data.format

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MobiParserTest {

    private fun sample() = requireNotNull(javaClass.getResourceAsStream("/samples/pg11.mobi"))

    @Test
    fun parsesMobiMetadata() {
        val book = MobiParser().parse(sample(), "pg11.mobi")

        assertEquals("Alice's Adventures in Wonderland", book.title)
        assertEquals("MOBI", book.formatName)
        assertEquals("en-US", book.language)
    }

    @Test
    fun decompressesPalmDocLz77Text() {
        val book = MobiParser().parse(sample(), "pg11.mobi")

        assertTrue("text too short", book.text.length > 50_000)
        assertTrue("missing body text", book.text.contains("Down the Rabbit-Hole"))
        assertTrue("missing author name in body", book.text.contains("Alice"))
    }

    @Test
    fun detectsChapters() {
        val book = MobiParser().parse(sample(), "pg11.mobi")
        assertTrue("expected >=10 chapters, got ${book.chapters.size}", book.chapters.size >= 10)

        var previousEnd = -1L
        for (chapter in book.chapters) {
            assertTrue("chapter offset must advance", chapter.charOffset >= previousEnd)
            previousEnd = chapter.charOffset + chapter.charLength
        }
        assertEquals(book.text.length.toLong(), previousEnd)
        assertEquals(0L, book.chapters.first().charOffset)
        assertEquals(book.chapters.indices.toList(), book.chapters.map { it.index })
    }

    @Test
    fun usesPalmDocRecordCountStripsTrailingDataAndCopiesOverlappingBackreferences() {
        val book = MobiParser().parse(palmDocWithTrailingData().inputStream(), "synthetic.mobi")

        assertEquals("abcabcabcabcabcabc", book.text)
        assertTrue(book.chapters.isNotEmpty())
    }

    /**
     * Two PalmDOC text records each encode abc + a six-byte overlapping copy.
     * Extra-data flags 3 append an overlap byte and one variable-size index
     * byte. A following record is deliberately non-text and must be ignored.
     */
    private fun palmDocWithTrailingData(): ByteArray {
        val firstText = byteArrayOf(3, 'a'.code.toByte(), 'b'.code.toByte(), 'c'.code.toByte(), 0x80.toByte(), 0x1B, 0, 0)
        val secondText = firstText.copyOf()
        val nonText = literal("SHOULD_NOT_BE_READ")
        val recordZero = 0x80
        val recordOne = 0x180
        val recordTwo = recordOne + firstText.size
        val recordThree = recordTwo + secondText.size
        val data = ByteArray(recordThree + nonText.size + 8)

        writeU16(data, 0x4C, 4)
        writeU32(data, 0x4E, recordZero)
        writeU32(data, 0x56, recordOne)
        writeU32(data, 0x5E, recordTwo)
        writeU32(data, 0x66, recordThree)

        writeU16(data, recordZero, 2)
        writeU32(data, recordZero + 4, 18)
        writeU16(data, recordZero + 8, 2)
        writeU16(data, recordZero + 10, 4096)
        val mobi = recordZero + 0x10
        data[mobi] = 'M'.code.toByte()
        data[mobi + 1] = 'O'.code.toByte()
        data[mobi + 2] = 'B'.code.toByte()
        data[mobi + 3] = 'I'.code.toByte()
        writeU32(data, mobi + 4, 0xE4)
        writeU32(data, mobi + 0x0C, 65001)
        writeU32(data, mobi + 0x40, 4)
        writeU32(data, mobi + 0xE0, 3)

        firstText.copyInto(data, recordOne)
        secondText.copyInto(data, recordTwo)
        nonText.copyInto(data, recordThree)
        return data
    }

    private fun literal(text: String): ByteArray {
        val out = ArrayList<Byte>()
        text.toByteArray().asList().chunked(8).forEach { chunk ->
            out += chunk.size.toByte()
            out += chunk
        }
        return out.toByteArray()
    }

    private fun writeU16(data: ByteArray, offset: Int, value: Int) {
        data[offset] = (value ushr 8).toByte()
        data[offset + 1] = value.toByte()
    }

    private fun writeU32(data: ByteArray, offset: Int, value: Int) {
        data[offset] = (value ushr 24).toByte()
        data[offset + 1] = (value ushr 16).toByte()
        data[offset + 2] = (value ushr 8).toByte()
        data[offset + 3] = value.toByte()
    }
}
