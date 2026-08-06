package com.fullreader.app.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SentenceSplitterTest {

    private fun texts(s: String): List<String> = SentenceSplitter.split(s).map { it.text }

    @Test fun `breaks on chinese punctuation`() {
        assertEquals(
            listOf("你好。", "今天天气不错！", "你去吗？"),
            texts("你好。今天天气不错！你去吗？")
        )
    }

    @Test fun `breaks on newline`() {
        assertEquals(listOf("第一行", "第二行"), texts("第一行\n第二行"))
    }

    @Test fun `double ellipsis breaks`() {
        val out = texts("他顿了顿……然后开口")
        assertEquals(2, out.size)
        assertTrue(out[0].contains("……"))
    }

    @Test fun `closing quote without punctuation breaks`() {
        assertEquals(listOf("「好。」", "「嗯」"), texts("「好。」「嗯」"))
    }

    @Test fun `long run without breakers cuts at comma`() {
        val longRun = "这" + "啊".repeat(190) + "，然后" + "好".repeat(80)
        val out = texts(longRun)
        assertEquals(2, out.size)
        assertTrue(out[0].length <= 260)
        assertTrue(out[0].endsWith("然后") || out[1].startsWith("然后") || out[0].contains("，然后"))
    }

    @Test fun `hard cut caps runaway text`() {
        val longRun = "啊".repeat(1000)
        val out = texts(longRun)
        assertTrue(out.size >= 4)
        out.forEach { assertTrue(it.length <= 261) }
    }

    @Test fun `concatenated output equals input`() {
        val text = "她说道：「回来！」他没有回头。故事还在继续……"
        val parts = SentenceSplitter.split(text)
        val rebuilt = parts.joinToString("") { it.text }
        assertEquals(text, rebuilt)
    }
}
