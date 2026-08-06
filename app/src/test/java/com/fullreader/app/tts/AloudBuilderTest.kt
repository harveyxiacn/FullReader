package com.fullreader.app.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AloudBuilderTest {

    @Test fun `dialogue gets role and emotion`() {
        val text = "他笑道：「真有意思！」"
        val tracker = RoleTracker(maxRoles = 2)
        val res = AloudBuilder.buildParagraph(text, 0, tracker, 0)

        assertTrue(res.utterances.isNotEmpty())
        val dialogue = res.utterances.first { it.isDialogue }
        assertEquals(RoleTracker.NARRATOR, dialogue.role) // speaker hasn't hit threshold
        assertTrue(dialogue.text.contains("真有意思"))
        // 「！」 → happy/excited pitch bump
        assertTrue(dialogue.emotion.pitch > 1.0f)
    }

    @Test fun `offsets are absolute and contiguous`() {
        val text = "她说：「你好。」然后走了。"
        val res = AloudBuilder.buildParagraph(text, 0, RoleTracker(maxRoles = 2), 0)
        assertTrue(res.utterances.size >= 2)
        for (u in res.utterances) {
            assertEquals(u.start + u.text.length, u.end)
            assertTrue(u.start >= 0 && u.end <= text.length)
            assertEquals(text.substring(u.start, u.end), u.text)
        }
    }

    @Test fun `resume offset respects baseIndex`() {
        val text = "第一段。\n第二段。"
        val tracker = RoleTracker(maxRoles = 2)
        val first = AloudBuilder.buildParagraph(text, 0, tracker, 0)
        val second = AloudBuilder.buildParagraph(text, first.endOffset, tracker, first.utterances.size)
        assertTrue(second.utterances.first().index >= first.utterances.size)
        assertEquals(text, text.substring(0, first.endOffset) + text.substring(first.endOffset))
        assertTrue(first.endOffset > 0)
    }

    @Test fun `paragraph stops at newline`() {
        val text = "第一行很长。\n第二行。"
        val res = AloudBuilder.buildParagraph(text, 0, RoleTracker(maxRoles = 2), 0)
        assertTrue(res.endOffset <= text.indexOf('\n') + 1)
        assertTrue(res.utterances.all { !it.text.contains('\n') })
    }

    @Test fun `empty paragraph advances past newline`() {
        val text = "\n正文"
        val res = AloudBuilder.buildParagraph(text, 0, RoleTracker(maxRoles = 2), 0)
        assertEquals(0, res.utterances.size)
        assertEquals(1, res.endOffset)
    }

    @Test fun `past-end returns empty`() {
        val res = AloudBuilder.buildParagraph("你好", 2, RoleTracker(maxRoles = 2), 0)
        assertEquals(0, res.utterances.size)
        assertEquals(2, res.endOffset)
    }

    @Test fun `recurring speaker keeps role across paragraphs`() {
        val threshold = RoleTracker.promoteThreshold
        val text1 = "小明说：「" + "好".repeat(threshold) + "」"
        val text2 = "小明说：「继续吧。」"
        val tracker = RoleTracker(maxRoles = 2)

        val p1 = AloudBuilder.buildParagraph(text1, 0, tracker, 0)
        assertTrue(p1.utterances.any { it.role == "R0" })

        // Same tracker, fresh buffer — the role map carries across.
        val p2 = AloudBuilder.buildParagraph(text2, 0, tracker, p1.utterances.size)
        val dialogue = p2.utterances.first { it.isDialogue }
        assertEquals("R0", dialogue.role)
    }
}
