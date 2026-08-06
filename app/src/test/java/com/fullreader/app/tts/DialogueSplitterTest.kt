package com.fullreader.app.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DialogueSplitterTest {

    private fun onlyDialogue(text: String): List<DialogueSplitter.Segment> =
        DialogueSplitter.split(text).filter { it.isDialogue }

    @Test fun `Chinese attribution before quote`() {
        val segments = DialogueSplitter.split("小明说：「你好。」他走了出去。")
        val d = segments.first { it.isDialogue }
        assertEquals("小明", d.speaker)
        assertEquals("你好。", d.text)
        // narration both sides preserved
        assertTrue(segments.any { !it.isDialogue && it.text.contains("他走了出去") })
    }

    @Test fun `Chinese attribution after quote`() {
        val segments = DialogueSplitter.split("「快跑！」小红喊道。")
        val d = segments.first { it.isDialogue }
        assertEquals("小红", d.speaker)
        assertEquals("快跑！", d.text)
    }

    @Test fun `CJK angle quotes`() {
        val d = onlyDialogue("「你好」林晚说道。").first()
        assertEquals("林晚", d.speaker)
        assertEquals("你好", d.text)
    }

    @Test fun `corner quotes with long verb`() {
        val d = onlyDialogue("林晚低声道：「小心。」").first()
        assertEquals("林晚", d.speaker)
    }

    @Test fun `pronoun attribution stays on narrator`() {
        val d = onlyDialogue("「你好」他说道。").first()
        assertNull(d.speaker)
    }

    @Test fun `English said-name attribution`() {
        val d = onlyDialogue("\"Hello,\" said Alice. She smiled.").first()
        assertEquals("Alice", d.speaker)
    }

    @Test fun `English name-said attribution`() {
        val d = onlyDialogue("\"Goodbye,\" Alice whispered softly.").first()
        assertEquals("Alice", d.speaker)
    }

    @Test fun `unattributed dialogue has no speaker`() {
        val d = onlyDialogue("窗外有人喊：「救命！」").first()
        assertNull(d.speaker)
    }

    @Test fun `apostrophe does not open dialogue`() {
        val text = "He said don't and it wasn't funny. \"Really?\" asked Tom."
        val d = onlyDialogue(text)
        assertEquals(1, d.size)
        assertEquals("Really?", d.first().text)
        assertEquals("Tom", d.first().speaker)
    }

    @Test fun `mixed paragraph full roundtrip`() {
        val text = "林晚笑道：「太好了。」转身，林晚低声道：「别担心。」"
        val segs = DialogueSplitter.split(text)
        assertTrue(segs.size >= 4)
        val first = segs.first { it.isDialogue }
        assertEquals("林晚", first.speaker)
        val second = segs.last { it.isDialogue }
        assertEquals("林晚", second.speaker)
        assertFalse(segs.any { it.text.isBlank() })
    }

    @Test fun `separated attribution does not invent a speaker`() {
        // 又 sits between the speaker and the verb — no name match, no junk role.
        val d = onlyDialogue("林晚笑道：「太好了。」又低声道：「别担心。」").last()
        assertNull(d.speaker)
    }
}
