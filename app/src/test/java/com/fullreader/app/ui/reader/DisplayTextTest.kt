package com.fullreader.app.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [DisplayText] is the single coordinate system shared by pagination, drawing,
 * the reading-aloud highlight, bookmarks and saved progress. If its two offset
 * mappings disagree by even one character, the highlight drifts off the spoken
 * sentence and resumed progress lands in the wrong place — so the round-trip is
 * pinned down exhaustively here rather than spot-checked.
 */
class DisplayTextTest {

    private val indent = DisplayText.INDENT

    // --- passthrough ------------------------------------------------------

    @Test fun `passthrough maps offsets unchanged`() {
        val d = DisplayText.of("第一段\n第二段", indent = false)
        assertEquals("第一段\n第二段", d.text)
        for (i in 0..d.text.length) {
            assertEquals(i, d.toSource(i))
            assertEquals(i, d.toDisplay(i))
        }
    }

    @Test fun `empty text is safe in both directions`() {
        val d = DisplayText.of("", indent = true)
        assertEquals("", d.text)
        assertEquals(0, d.toSource(0))
        assertEquals(0, d.toDisplay(0))
    }

    // --- indentation ------------------------------------------------------

    @Test fun `every paragraph gains one indent`() {
        val d = DisplayText.of("甲\n乙\n丙", indent = true)
        assertEquals("${indent}甲\n${indent}乙\n${indent}丙", d.text)
    }

    @Test fun `paragraphs already indented are left alone`() {
        // Chinese TXT files usually ship with their own leading spaces; adding
        // a second indent would push those paragraphs twice as far in.
        val source = "${indent}甲\n乙"
        val d = DisplayText.of(source, indent = true)
        assertEquals("${indent}甲\n${indent}乙", d.text)
    }

    @Test fun `blank lines are not indented`() {
        val d = DisplayText.of("甲\n\n乙", indent = true)
        assertEquals("${indent}甲\n\n${indent}乙", d.text)
    }

    @Test fun `leading newline does not produce a stray indent`() {
        val d = DisplayText.of("\n甲", indent = true)
        assertEquals("\n${indent}甲", d.text)
    }

    // --- round trips ------------------------------------------------------

    @Test fun `source to display to source is the identity`() {
        val source = "第一段落。\n第二段落，稍微长一点。\n\n第四段。"
        val d = DisplayText.of(source, indent = true)
        for (i in 0..source.length) {
            assertEquals("source offset $i", i, d.toSource(d.toDisplay(i)))
        }
    }

    @Test fun `display offsets recover the same character`() {
        val source = "甲乙丙\n丁戊己\n庚辛壬"
        val d = DisplayText.of(source, indent = true)
        for (i in source.indices) {
            val shown = d.toDisplay(i)
            assertEquals("char at source $i", source[i], d.text[shown])
        }
    }

    @Test fun `mapping is monotonic in both directions`() {
        val source = "一\n二二\n三三三\n四四四四"
        val d = DisplayText.of(source, indent = true)
        var previous = -1
        for (i in 0..source.length) {
            val shown = d.toDisplay(i)
            assertTrue("toDisplay must not go backwards at $i", shown > previous)
            previous = shown
        }
        var lastSource = -1
        for (i in 0..d.text.length) {
            val src = d.toSource(i)
            assertTrue("toSource must not go backwards at $i", src >= lastSource)
            lastSource = src
        }
    }

    @Test fun `end of text maps to end of text`() {
        val source = "甲\n乙"
        val d = DisplayText.of(source, indent = true)
        assertEquals(d.text.length, d.toDisplay(source.length))
        assertEquals(source.length, d.toSource(d.text.length))
    }

    // --- robustness -------------------------------------------------------

    @Test fun `out of range offsets are coerced rather than thrown`() {
        val d = DisplayText.of("甲\n乙", indent = true)
        assertEquals(0, d.toSource(-5))
        assertTrue(d.toDisplay(9_999) <= d.text.length)
        assertTrue(d.toSource(9_999) >= 0)
    }

    @Test fun `text with no paragraph breaks still round-trips`() {
        val source = "一整段没有任何换行的文字"
        val d = DisplayText.of(source, indent = true)
        assertEquals("${indent}$source", d.text)
        for (i in 0..source.length) {
            assertEquals(i, d.toSource(d.toDisplay(i)))
        }
    }

    @Test fun `passthrough avoids copying the string`() {
        val source = "不需要缩进"
        val d = DisplayText.of(source, indent = false)
        assertSame(source, d.text)
    }
}
