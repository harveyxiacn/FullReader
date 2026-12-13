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

    // --- False-friend regressions -------------------------------------

    @Test fun `weather is not anger`() {
        assertEquals(Emotion.NEUTRAL, EmotionAnalyzer.classify("今天天气很好"))
    }

    @Test fun `politeness is not anger`() {
        assertEquals(Emotion.NEUTRAL, EmotionAnalyzer.classify("他客气地说"))
    }

    @Test fun `breath and tone words are not anger`() {
        assertEquals(Emotion.NEUTRAL, EmotionAnalyzer.classify("他的语气很平淡"))
        assertEquals(Emotion.NEUTRAL, EmotionAnalyzer.classify("屋里飘着香气"))
        assertEquals(Emotion.NEUTRAL, EmotionAnalyzer.classify("他一点力气也没有"))
    }

    @Test fun `sigh no longer double-counts sad and angry`() {
        // Old bug: 叹了口气 hit both SAD (叹) and ANGRY (气 inside 口气).
        assertEquals(Emotion.SAD, EmotionAnalyzer.classify("叹了口气"))
    }

    @Test fun `cold laughs read as anger not joy`() {
        assertEquals(Emotion.ANGRY, EmotionAnalyzer.classify("他冷笑一声"))
        assertEquals(Emotion.ANGRY, EmotionAnalyzer.classify("她狞笑着看向他"))
        assertEquals(Emotion.ANGRY, EmotionAnalyzer.classify("他讥笑了一句"))
        assertEquals(Emotion.ANGRY, EmotionAnalyzer.classify("众人嘲笑他"))
    }

    @Test fun `bitter laughs read as sad not joy`() {
        assertEquals(Emotion.SAD, EmotionAnalyzer.classify("苦笑着摇头"))
        assertEquals(Emotion.SAD, EmotionAnalyzer.classify("他惨笑一声"))
        assertEquals(Emotion.SAD, EmotionAnalyzer.classify("干笑两声"))
    }

    @Test fun `mocking tone beats a bare laugh character`() {
        // 嘲讽 (ANGRY, score 2) must outweigh the lone 笑 (HAPPY, score 1).
        assertEquals(Emotion.ANGRY, EmotionAnalyzer.classify("嘲讽地笑"))
    }

    @Test fun `idiom outweighs a single opposite cue`() {
        // 火冒三丈 is a 4-char idiom (score 3) and must beat the bare 笑 (score 1).
        assertEquals(Emotion.ANGRY, EmotionAnalyzer.classify("他表面笑，实则火冒三丈"))
    }

    // --- Prosody / pauses ----------------------------------------------

    @Test fun `sad pauses longer than angry`() {
        val sad = EmotionAnalyzer.analyze("她泪流满面", isDialogue = false, isQuestion = false)
        val angry = EmotionAnalyzer.analyze("他怒吼", isDialogue = false, isQuestion = false)
        assertTrue(sad.pauseAfterMs > angry.pauseAfterMs)
    }

    @Test fun `terminal punctuation adds extra pause`() {
        val withPeriod = EmotionAnalyzer.analyze("那是一个秋天的傍晚。", isDialogue = false, isQuestion = false)
        val withComma = EmotionAnalyzer.analyze("那是一个秋天的傍晚，", isDialogue = false, isQuestion = false)
        assertTrue(withPeriod.pauseAfterMs > withComma.pauseAfterMs)
    }

    @Test fun `pauseFor exposes the same computation analyze uses`() {
        val style = EmotionAnalyzer.NEUTRAL
        assertEquals(style.pauseAfterMs, EmotionAnalyzer.pauseFor(style, "没有终止符"))
        assertEquals(style.pauseAfterMs + 80, EmotionAnalyzer.pauseFor(style, "有终止符。"))
    }
}
