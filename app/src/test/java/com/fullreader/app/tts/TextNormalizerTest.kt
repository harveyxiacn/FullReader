package com.fullreader.app.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextNormalizerTest {

    // --- Blank / never throws ------------------------------------------

    @Test fun `blank input returns empty string`() {
        assertEquals("", TextNormalizer.normalize(""))
        assertEquals("", TextNormalizer.normalize("   "))
        assertEquals("", TextNormalizer.normalize("\n\t"))
    }

    @Test fun `never throws on pathological input`() {
        val inputs = listOf(
            "1".repeat(50),
            "#".repeat(30),
            "~~~~~~~~~~",
            "。".repeat(20) + "！".repeat(20),
            "3.".repeat(10),
            "%%%%%",
            "@@@@@",
        )
        for (input in inputs) {
            TextNormalizer.normalize(input) // must not throw
        }
    }

    // --- Junk symbol runs -------------------------------------------------

    @Test fun `equals-sign divider is dropped`() {
        assertEquals("", TextNormalizer.normalize("====="))
    }

    @Test fun `dash divider is dropped`() {
        assertEquals("", TextNormalizer.normalize("-----"))
    }

    @Test fun `spaced star scene break is dropped`() {
        assertEquals("", TextNormalizer.normalize("*  *  *"))
    }

    @Test fun `wave dash divider is dropped`() {
        assertEquals("", TextNormalizer.normalize("～～～"))
    }

    @Test fun `fullwidth underscore divider is dropped`() {
        assertEquals("", TextNormalizer.normalize("＿＿＿"))
    }

    @Test fun `reference mark divider is dropped`() {
        assertEquals("", TextNormalizer.normalize("※※※"))
    }

    @Test fun `box-drawing divider is dropped`() {
        assertEquals("", TextNormalizer.normalize("──────"))
    }

    @Test fun `divider between paragraphs is dropped and text rejoins cleanly`() {
        assertEquals("正文结束", TextNormalizer.normalize("正文\n=====\n结束"))
    }

    @Test fun `short punctuation runs under three are left alone`() {
        // Only 3+ identical repeats count as a "run" — two dashes is normal prose.
        assertEquals("一二--三", TextNormalizer.normalize("一二--三"))
    }

    // --- Repeated expressive punctuation -----------------------------------

    @Test fun `repeated exclamation marks collapse to one`() {
        assertEquals("你说什么！", TextNormalizer.normalize("你说什么！！！！"))
    }

    @Test fun `repeated question marks collapse to one`() {
        assertEquals("真的吗？", TextNormalizer.normalize("真的吗？？？"))
    }

    // --- Numbers -----------------------------------------------------------

    @Test fun `chapter ordinal single digit`() {
        assertEquals("第三章", TextNormalizer.normalize("第3章"))
    }

    @Test fun `chapter ordinal multi digit uses full cardinal reading`() {
        assertEquals("第一百二十三章", TextNormalizer.normalize("第123章"))
    }

    @Test fun `chapter ordinal works for other section words`() {
        assertEquals("第五回", TextNormalizer.normalize("第5回"))
        assertEquals("第二卷", TextNormalizer.normalize("第2卷"))
    }

    @Test fun `plain quantity uses cardinal reading`() {
        assertEquals("三千元", TextNormalizer.normalize("3000元"))
    }

    @Test fun `year reads digit by digit with the ideographic zero`() {
        assertEquals("二〇二四年", TextNormalizer.normalize("2024年"))
    }

    @Test fun `percent converts to bai fen zhi`() {
        assertEquals("百分之五", TextNormalizer.normalize("5%"))
    }

    @Test fun `decimal reads integer part cardinally and fraction digit by digit`() {
        assertEquals("三点五", TextNormalizer.normalize("3.5"))
        assertEquals("十二点三四", TextNormalizer.normalize("12.34"))
    }

    @Test fun `cardinal conversion elides zero correctly`() {
        assertEquals("一百零五", TextNormalizer.normalize("105"))
        assertEquals("一千", TextNormalizer.normalize("1000"))
        assertEquals("一万", TextNormalizer.normalize("10000"))
    }

    @Test fun `cardinal conversion handles the ten to nineteen elision only when leading`() {
        assertEquals("十五", TextNormalizer.normalize("15"))
        // Not leading (follows a 万 group) — must keep the full 一十.
        assertEquals("一万零一十五", TextNormalizer.normalize("10015"))
    }

    @Test fun `eight digit number is still a full cardinal reading`() {
        assertEquals("一千二百三十四万五千六百七十八", TextNormalizer.normalize("12345678"))
    }

    @Test fun `nine or more digits read digit by digit like a phone number`() {
        assertEquals("一三八〇〇〇〇一二三四", TextNormalizer.normalize("13800001234"))
    }

    @Test fun `leading-zero code reads digit by digit`() {
        assertEquals("〇七五五", TextNormalizer.normalize("0755"))
    }

    @Test fun `tilde between numbers becomes dao`() {
        assertEquals("温度三到五度", TextNormalizer.normalize("温度3~5度"))
    }

    // --- Symbols -------------------------------------------------------

    @Test fun `ampersand becomes he`() {
        assertEquals("A和B", TextNormalizer.normalize("A&B"))
    }

    @Test fun `at sign becomes aite`() {
        assertEquals("联系我艾特小明", TextNormalizer.normalize("联系我@小明"))
    }

    @Test fun `celsius symbol becomes shesihdu`() {
        assertEquals("今天三十六摄氏度", TextNormalizer.normalize("今天36℃"))
    }

    @Test fun `hash with digits becomes a numbered reference`() {
        assertEquals("排名三号", TextNormalizer.normalize("排名#3"))
    }

    @Test fun `bare hash is dropped`() {
        assertEquals("这是标签", TextNormalizer.normalize("这是#标签"))
    }

    // --- URLs / emails -------------------------------------------------

    @Test fun `url is stripped without eating trailing text`() {
        assertEquals("详见了解更多", TextNormalizer.normalize("详见http://example.com了解更多"))
    }

    @Test fun `email is stripped without eating trailing text`() {
        assertEquals("联系邮箱谢谢", TextNormalizer.normalize("联系邮箱test@example.com谢谢"))
    }

    // --- Whitespace ------------------------------------------------------

    @Test fun `spaces between CJK characters are dropped`() {
        assertEquals("我有一个苹果", TextNormalizer.normalize("我 有 一个 苹果"))
    }

    @Test fun `spaces between CJK and latin are preserved`() {
        assertEquals("他说 OK 的", TextNormalizer.normalize("他说 OK 的"))
    }

    @Test fun `runs of spaces collapse`() {
        assertEquals("a b", TextNormalizer.normalize("a     b"))
    }

    @Test fun `leading and trailing whitespace is trimmed`() {
        assertEquals("你好", TextNormalizer.normalize("  你好  "))
    }

    // --- Polyphone table -------------------------------------------------

    @Test fun `bank uses the hang homophone spelling`() {
        assertEquals("他在银航工作", TextNormalizer.normalize("他在银行工作"))
    }

    @Test fun `repeat uses the chong homophone spelling`() {
        assertEquals("这是崇复的内容", TextNormalizer.normalize("这是重复的内容"))
    }

    @Test fun `autobiography uses the zhuan homophone spelling`() {
        assertEquals("这是他的自撰", TextNormalizer.normalize("这是他的自传"))
    }

    @Test fun `adverbial 地 is rewritten to 的`() {
        assertEquals("她慢慢的走了", TextNormalizer.normalize("她慢慢地走了"))
    }

    @Test fun `place-noun 地 is left untouched`() {
        // 地方/大地 use 地 as "place" (dì) — must NOT be rewritten to 的.
        assertEquals("这个地方很美", TextNormalizer.normalize("这个地方很美"))
    }

    @Test fun `unlisted polyphone characters are conservatively left alone`() {
        // 得/了/单/藏/处/数 are deliberately not in the table — too context
        // dependent to fix safely. The words should survive unchanged.
        assertEquals("他跑得很快，也懂得了道理", TextNormalizer.normalize("他跑得很快，也懂得了道理"))
    }

    // --- Idempotence -------------------------------------------------------

    @Test fun `idempotent on already-normalized text`() {
        val once = TextNormalizer.normalize("第123章：银行里，她慢慢地说，「3.5%的利息，2024年到账」")
        val twice = TextNormalizer.normalize(once)
        assertEquals(once, twice)
    }

    @Test fun `idempotent across a variety of inputs`() {
        val samples = listOf(
            "=====\n第3章 序幕\n=====",
            "他打电话13800001234给银行",
            "今天36℃，湿度5%，气温还会涨3~5度",
            "详见http://example.com，联系test@example.com",
            "她轻声地说：「你好！！！」",
            "",
            "   ",
            "普通的一句话，没有任何特殊符号。",
        )
        for (s in samples) {
            val once = TextNormalizer.normalize(s)
            val twice = TextNormalizer.normalize(once)
            assertEquals("not idempotent for: $s", once, twice)
        }
    }

    @Test fun `plain narration passes through unchanged`() {
        val text = "那是一个秋天的傍晚，风很轻。"
        assertEquals(text, TextNormalizer.normalize(text))
    }

    @Test fun `output is never blank for non-blank meaningful input`() {
        assertTrue(TextNormalizer.normalize("你好").isNotBlank())
    }
}
