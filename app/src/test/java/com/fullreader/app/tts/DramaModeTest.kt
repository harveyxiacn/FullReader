package com.fullreader.app.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DramaModeTest {
    private val roles = mapOf("林晚" to "R0", "陆川" to "R1")
    private val tracker = RoleTracker().apply { restore(roles) }
    private val intro = "林晚问道：“在哪？”\n陆川说：“前面。”\n"

    @Test fun paragraphLookaheadStopsAtAChapterBoundaryWithoutNewline() {
        val first = "林晚问道：“你要去哪里？”"
        val second = "陆川说：“回家。”"
        val text = first + second
        val prefix = AloudBuilder.buildParagraph(text, 0, tracker, 0, chapterEnd = first.length)
        assertEquals(first.length, prefix.endOffset)
        assertTrue(prefix.utterances.isNotEmpty())
        assertTrue(prefix.utterances.all { it.end <= first.length })
        val suffix = AloudBuilder.buildParagraph(text, prefix.endOffset, tracker, 10, chapterStart = first.length)
        assertEquals(text.length, suffix.endOffset)
        assertEquals("陆川", suffix.utterances.last().speaker)
        assertEquals("回家。", suffix.utterances.last().text)
    }

    @Test fun bundledSceneHasTwoRecognizableActorsAndKeepsTheStory() {
        val scene = File("src/main/assets/rain_scene.txt").readText()
        val cast = RoleTracker().apply { prepareScene(scene, 0) }
        assertEquals(setOf("林晚", "陆川"), cast.promotedSpeakers.keys)
        val lines = mutableListOf<Utterance>()
        var offset = 0
        while (offset < scene.length) {
            val paragraph = AloudBuilder.buildParagraph(
                scene, offset, cast, lines.size, dramaMode = true,
                distinctVoiceRoles = cast.promotedSpeakers.values.toSet(),
            )
            lines.addAll(paragraph.utterances)
            assertTrue(paragraph.endOffset > offset)
            offset = paragraph.endOffset
        }
        val narration = lines.filterNot { it.isDialogue }.map { it.text }
        assertEquals(1, narration.count { it == "林晚低声说：" })
        assertEquals(1, narration.count { it == "陆川问道：" })
        assertFalse("陆川惊呼：" in narration)
        assertTrue("陆川压低了声音，把外套铺在椅子上。" in narration)
        assertEquals("那只小猫踩了两下外套，终于闭上眼睛。", lines.last().text)
        val dialogue = lines.filter { it.isDialogue }
        assertEquals(2, dialogue.map { it.role }.distinct().size)
        assertTrue(dialogue.all { it.role == cast.promotedSpeakers[it.speaker] })
        assertEquals(Emotion.EXCITED, dialogue.single { it.text == "它还活着！" }.emotion.emotion)
        assertEquals(Emotion.GENTLE, dialogue.single { it.text == "你吓着它了。" }.emotion.emotion)
        assertEquals(Emotion.HAPPY, dialogue.single { it.text == "你先替我抱一会儿。" }.emotion.emotion)
    }

    private fun read(
        text: String,
        drama: Boolean = true,
        voices: Set<String> = roles.values.toSet(),
        from: Int = 0,
        chapter: Int = 0,
        rolePlay: Boolean = true,
    ): List<Utterance> {
        val result = mutableListOf<Utterance>()
        var offset = from
        while (offset < text.length) {
            val paragraph = AloudBuilder.buildParagraph(
                text, offset, tracker, result.size, normalize = false, rolePlay = rolePlay,
                dramaMode = drama, distinctVoiceRoles = voices, chapterIndex = chapter,
            )
            assertTrue(paragraph.endOffset > offset)
            offset = paragraph.endOffset
            result.addAll(paragraph.utterances)
        }
        result.forEachIndexed { index, line ->
            assertEquals(index, line.index)
            assertEquals(text.substring(line.start, line.end), line.text)
            assertTrue(line.start >= from)
            if (index > 0) assertTrue(result[index - 1].end <= line.start)
        }
        return result
    }

    @Test fun introductionsStayButLaterDirectionsAreActed() {
        val lines = read(intro + "林晚低声说：“你听见了吗？”\n“听见了！”陆川惊呼。")
        assertEquals(listOf("林晚问道：", "在哪？", "陆川说：", "前面。", "你听见了吗？", "听见了！"), lines.map { it.text })
        assertEquals(listOf("R0", "R1"), lines.takeLast(2).map { it.role })
        val (quiet, startled) = lines.takeLast(2).map { it.emotion }
        assertEquals(Emotion.GENTLE, quiet.emotion)
        assertEquals(Emotion.EXCITED, startled.emotion)
        assertTrue(quiet.volume < startled.volume && quiet.rate < startled.rate)
        assertTrue(quiet.pauseAfterMs > startled.pauseAfterMs)
    }

    @Test fun neverCutAnActionOrAnUncertainAttribution() {
        val cases = listOf(
            "林晚看着陆川问道：", "陆川放下杯子问道：", "她低声说：", "路人说道：",
            "陆川警告：", "有人喊道：", "我听说：", "林晚把门关上，低声说：",
        )
        for (cue in cases) {
            val lines = read(intro + cue + "“别过来。”")
            assertTrue(cue, lines.any { it.text == cue })
        }
        for (action in listOf("陆川说不出话来。", "林晚说完就走了。", "陆川答应了。", "林晚叫醒了他。")) {
            val lines = read(intro + "“请进。”" + action)
            assertEquals(action, lines.last().text)
            assertEquals(null, lines.last { it.isDialogue }.speaker)
        }
    }

    @Test fun firstAndLastActionsSurviveAroundExactCueRanges() {
        val lines = read(intro + "雨停了。林晚笑道：“走吧。”\n“好。”陆川答道。两人走出了门。")
        assertEquals(listOf("雨停了。", "走吧。", "好。", "两人走出了门。"), lines.drop(4).map { it.text })
        assertEquals(Emotion.HAPPY, lines[5].emotion.emotion)
    }

    @Test fun anActionDoesNotTurnIntoANewActorOrLoseItsSubject() {
        val lines = read(intro + "陆川点头说：“走。”\n林晚笑问：“真的？”\n“嗯。”陆川低声说，转身离开。")
        assertEquals(listOf("陆川点头说：", "林晚笑问：", "陆川低声说，转身离开。"),
            lines.drop(4).filterNot { it.isDialogue }.map { it.text })
        assertEquals(listOf("陆川", "林晚", "陆川"), lines.drop(4).filter { it.isDialogue }.map { it.speaker })
    }

    @Test fun continuingOneInterruptedLineRemovesTheCueOnlyOnce() {
        val lines = read(intro + "“过来，”林晚低声说，“小心台阶。”")
        assertEquals(listOf("过来，", "小心台阶。"), lines.drop(4).map { it.text })
        assertTrue(lines.drop(4).all { it.speaker == "林晚" && it.emotion.emotion == Emotion.GENTLE })
    }

    @Test fun neverOmitForSharedRolesWalkOnsOrVerbatim() {
        val text = intro + "林晚低声说：“慢一点。”\n唐岚说道：“你好。”"
        assertEquals("林晚低声说：", read(text, drama = false)[4].text)
        assertEquals("林晚低声说：", read(text, voices = setOf("R1"))[4].text)
        assertEquals("林晚低声说：", read(text, rolePlay = false)[4].text)
        assertEquals("唐岚说道：", read(text)[5].text)
        assertFalse(TtsSettings().dramaMode)
    }

    @Test fun resumeInsideAQuoteKeepsSpeakerDirectionAndPosition() {
        val text = intro + "林晚低声说：“别动。听我说。”"
        val start = text.indexOf("听我说")
        val line = read(text, from = start).single()
        assertEquals(start, line.start)
        assertEquals("听我说。", line.text)
        assertEquals("R0", line.role)
        assertEquals(Emotion.GENTLE, line.emotion.emotion)
    }

    @Test fun reprocessingOrChangingChapterRetainsFirstIntroduction() {
        val text = intro + "林晚低声说：“别动。”"
        read(text)
        assertEquals("林晚问道：", read(text).first().text)
        assertEquals("林晚低声说：", read(text, from = intro.length, chapter = 1).first().text)
    }

    @Test fun togglingModesCannotPromoteAWalkOnOrDoubleTheLineCount() {
        val text = intro + "唐岚说：“我来。”"
        repeat(6) { read(text, drama = it % 2 == 0) }
        assertEquals(roles, tracker.promotedSpeakers)
        assertEquals(listOf(1, 1), tracker.badges.map { it.lineCount })
    }

    @Test fun aQuoteAcrossSixHundredKeepsAllSentencesAndNoRepeats() {
        val text = "雨".repeat(570) + "。林晚轻声说：“" + "别怕。".repeat(35) + "”门开了。"
        val lines = read(text)
        val words = lines.filter { it.isDialogue }
        assertEquals(35, words.size)
        assertTrue(words.all { it.role == "R0" && it.emotion.emotion == Emotion.GENTLE })
        assertEquals("门开了。", lines.last().text)
    }
}
