package com.fullreader.app.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression corpus for conservative dialogue attribution.
 *
 * These examples deliberately keep narration around the quote.  A cue such as
 * “说完便走了” describes an action and must not become a character name, while
 * a standalone “林晚低声说” is a usable delivery direction.
 */
class DialogueAttributionRegressionTest {

    private fun dialogues(text: String): List<DialogueSplitter.Segment> =
        DialogueSplitter.split(text).filter { it.isDialogue }

    private fun assertLine(
        line: DialogueSplitter.Segment,
        speaker: String?,
        speech: String,
        tag: String? = null,
    ) {
        assertEquals(speaker, line.speaker)
        assertEquals(speech, line.text)
        if (tag != null) assertEquals(tag, line.deliveryTag)
    }

    @Test fun `before and after Chinese cues retain the speaker and delivery`() {
        val before = dialogues("林晚低声说：“你听见了吗？”").single()
        assertLine(before, "林晚", "你听见了吗？", "低声说")

        val after = dialogues("“快走！”陆川喊道。").single()
        assertLine(after, "陆川", "快走！", "喊道")

        val corner = dialogues("「别担心。」林晚轻声说道。").single()
        assertLine(corner, "林晚", "别担心。", "轻声说道")
    }

    @Test fun `English said name attribution works in both orders`() {
        val saidName = dialogues("\"Hello,\" said Alice.").single()
        assertLine(saidName, "Alice", "Hello,", "said")

        val nameSaid = dialogues("\"Goodbye,\" Alice whispered.").single()
        assertLine(nameSaid, "Alice", "Goodbye,", "whispered")
    }

    @Test fun `nested alternate quotes stay in one dialogue span`() {
        val text = "林晚说：“他只留下‘等等’两个字。”"
        val line = dialogues(text).single()
        assertLine(line, "林晚", "他只留下‘等等’两个字。", "说")
        assertEquals(text.indexOf('“') + 1, line.start)
    }

    @Test fun `short classical name and dao work on either side of dialogue`() {
        assertLine(dialogues("林晚道：“今天很晚了。”").single(), "林晚", "今天很晚了。", "道")
        assertLine(dialogues("“等我。”张三丰道。").single(), "张三丰", "等我。", "道")
        assertLine(dialogues("“走吧。”小明道。").single(), "小明", "走吧。", "道")
    }

    @Test fun `words ending in dao cannot acquire an identity or be elided`() {
        for (prefix in listOf("王明知道", "小李写道", "李记者报道", "林中小道", "城市街道",
            "她道", "那人道", "众人道", "林晚心想道", "陆川看向小明道")) {
            val turn = dialogues("$prefix：“等等。”").single()
            assertNull(prefix, turn.speaker)
            assertNull(prefix, turn.cueRange)
        }
    }

    @Test fun `adverbs actions and direction-only cues preserve their text`() {
        val again = dialogues("陆川又轻声问道：“真的吗？”").single()
        assertLine(again, "陆川", "真的吗？", "轻声问道")
        assertNull(again.cueRange)
        val shook = dialogues("林晚摇头道：“不用了。”").single()
        assertLine(shook, "林晚", "不用了。", "摇头道")
        assertNull(shook.cueRange)
        val direction = dialogues("陆川关上门，低声说：“等一下。”").single()
        assertLine(direction, null, "等一下。", "低声说")
        assertNull(direction.cueRange)
        assertEquals(Emotion.GENTLE, EmotionAnalyzer.emotionFromTag(again.deliveryTag)?.emotion)
    }

    @Test fun `pronouns and ambiguous action subjects do not become speakers`() {
        assertNull(dialogues("她低声说：“我没事。”").single().speaker)
        assertNull(dialogues("林晚看着陆川问道：“你还好吗？”").single().speaker)
        assertNull(dialogues("窗外有人喊：“救命！”").single().speaker)
    }

    @Test fun `action or report wording is not a dialogue attribution`() {
        val cases = listOf(
            "林晚说完便走了。“再见。”",
            "陆川说不出话来。“我……我不知道。”",
            "他答应了。“好。”",
            "我去叫醒她。“起床了。”",
            "小说里写道：“雨停了。”",
        )
        for (text in cases) {
            assertNull("unexpected speaker in $text", dialogues(text).single().speaker)
        }
    }

    @Test fun `interrupted dialogue carries one speaker across a middle cue`() {
        val lines = dialogues("“我知道，”林晚说，“你已经尽力了。”")
        assertEquals(2, lines.size)
        assertLine(lines[0], "林晚", "我知道，", "说")
        assertLine(lines[1], "林晚", "你已经尽力了。", "说")
        assertTrue(lines[1].start > lines[0].start)
    }

    @Test fun `a following sentence does not inherit a one shot attribution`() {
        val lines = dialogues("“我来。”陆川说。“你先走。”")
        assertEquals(2, lines.size)
        assertLine(lines[0], "陆川", "我来。", "说")
        assertLine(lines[1], null, "你先走。")
    }

    @Test fun `a colon introduces the named second turn`() {
        val lines = dialogues("“我来。”陆川说：“你先走。”")
        assertEquals(2, lines.size)
        assertLine(lines[0], null, "我来。")
        assertLine(lines[1], "陆川", "你先走。", "说")
    }

    @Test fun `speaker and offsets remain tied to original text`() {
        val text = "雨声很大。林晚低声说：「听，猫还在叫。」"
        val line = dialogues(text).single()
        assertEquals("听，猫还在叫。", line.text)
        assertEquals(text.indexOf('「') + 1, line.start)
        assertEquals(line.start + line.text.length, line.start + "听，猫还在叫。".length)
    }
}
