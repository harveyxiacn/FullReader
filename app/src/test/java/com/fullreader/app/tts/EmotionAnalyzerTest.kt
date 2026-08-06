package com.fullreader.app.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EmotionAnalyzerTest {

    @Test fun `anger is loudest`() {
        val style = EmotionAnalyzer.analyze("「你给我滚开！」他怒吼道", isDialogue = true, isQuestion = false)
        assertEquals(Emotion.ANGRY, style.emotion)
        assertTrue(style.pitch > 1.0f)
        assertTrue(style.rate > 1.0f)
    }

    @Test fun `sadness is slow and quiet`() {
        val style = EmotionAnalyzer.analyze("她哽咽着说，泪流满面。", isDialogue = false, isQuestion = false)
        assertEquals(Emotion.SAD, style.emotion)
        assertTrue(style.rate < 1.0f)
        assertTrue(style.volume < 1.0f)
    }

    @Test fun `joy raises pitch`() {
        val style = EmotionAnalyzer.analyze("「太好了！」她眉开眼笑地喊道", isDialogue = true, isQuestion = false)
        assertEquals(Emotion.HAPPY, style.emotion)
        assertTrue(style.pitch > 1.0f)
    }

    @Test fun `gentle lowers pitch and rate`() {
        val style = EmotionAnalyzer.analyze("他轻声细语地在她耳边呢喃", isDialogue = false, isQuestion = false)
        assertEquals(Emotion.GENTLE, style.emotion)
        assertTrue(style.pitch < 1.0f)
        assertTrue(style.rate < 1.0f)
    }

    @Test fun `excited beats happy on tie`() {
        val style = EmotionAnalyzer.analyze("他兴奋地大笑", isDialogue = false, isQuestion = false)
        assertEquals(Emotion.EXCITED, style.emotion)
    }

    @Test fun `anger beats excitement`() {
        val style = EmotionAnalyzer.analyze("他愤怒地尖叫", isDialogue = false, isQuestion = false)
        assertEquals(Emotion.ANGRY, style.emotion)
    }

    @Test fun `question raises pitch`() {
        val neutral = EmotionAnalyzer.analyze("他说", isDialogue = true, isQuestion = false)
        val question = EmotionAnalyzer.analyze("你说什么？", isDialogue = true, isQuestion = true)
        assertTrue(question.pitch > neutral.pitch)
    }

    @Test fun `plain narration stays neutral`() {
        val style = EmotionAnalyzer.analyze("那是一个秋天的傍晚。", isDialogue = false, isQuestion = false)
        assertEquals(Emotion.NEUTRAL, style.emotion)
    }
}
