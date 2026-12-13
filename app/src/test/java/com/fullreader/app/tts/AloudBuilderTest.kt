package com.fullreader.app.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AloudBuilderTest {

    @Test fun `infer only two standalone replies after an established exchange`() {
        val tracker = RoleTracker()
        fun read(line: String) = AloudBuilder.buildParagraph(line, 0, tracker, 0).utterances.last()
        read("林晚说：“回来。”")
        read("陆川说：“马上。”")
        read("林晚问道：“听见了吗？”")
        assertEquals("陆川", read("“听见了。”").speaker)
        assertTrue(read("“好。”").inferredSpeaker)
        assertEquals(null, read("“等一下。”").speaker)
        read("林晚说：“别走。”")
        read("陆川说：“好的。”")
        read("林晚说：“谢谢。”")
        read("几天过去了。")
        assertEquals(null, read("“你是谁？”").speaker)
    }

    @Test fun `speech direction before or after a line shapes the actual utterance`() {
        val text = "林晚低声说：“我知道了。” “我知道了！”陆川怒喝道。门关上了。"
        val lines = AloudBuilder.buildParagraph(text, 0, RoleTracker(), 0).utterances
        val (soft, angry) = lines.filter { it.isDialogue }
        assertEquals("林晚", soft.speaker)
        assertEquals("陆川", angry.speaker)
        assertEquals(Emotion.GENTLE, soft.emotion.emotion)
        assertEquals(Emotion.ANGRY, angry.emotion.emotion)
        assertTrue(soft.emotion.volume < angry.emotion.volume && soft.emotion.rate < angry.emotion.rate)
        assertTrue(lines.filterNot { it.isDialogue }.all { it.role == RoleTracker.NARRATOR })
        assertTrue(lines.all { text.substring(it.start, it.end) == it.text })
    }

    @Test fun `a question in the second sentence does not lift the first sentence`() {
        val lines = AloudBuilder.buildParagraph("“我来了。你在哪？”", 0, RoleTracker(), 0).utterances
        assertTrue(lines[1].emotion.pitch > lines[0].emotion.pitch)
    }

    @Test fun `unrelated narration and a following speaker do not direct a line`() {
        val text = "众人怒吼。“可以。”林晚低声说：“走吧。”"
        val lines = AloudBuilder.buildParagraph(text, 0, RoleTracker(), 0).utterances.filter { it.isDialogue }
        assertEquals(null, lines[0].speaker)
        assertEquals(Emotion.NEUTRAL, lines[0].emotion.emotion)
        assertEquals(Emotion.GENTLE, lines[1].emotion.emotion)
    }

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
