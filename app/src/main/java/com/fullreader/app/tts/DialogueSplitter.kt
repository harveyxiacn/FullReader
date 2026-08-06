package com.fullreader.app.tts

/**
 * Splits a paragraph into narration + dialogue segments and, where possible,
 * attributes quoted speech to a speaker name.
 *
 * Handles the common Chinese conventions (「」『』 "…" ‘…' with 说/道/喊/叫
 * attribution before or after the quote) and English ("…" said Alice. /
 * "…", Alice said.). Attribution is best-effort — an unattributed or
 * mis-attributed line simply stays on the narrator role voice, and pronoun /
 * generic speakers (他、她、有人…) are deliberately not treated as names.
 */
object DialogueSplitter {

    data class Segment(
        /** Speaker name when a usable attribution was detected, else null. */
        val speaker: String?,
        val isDialogue: Boolean,
        val text: String,
        /** Offset of [text] within the input. */
        val start: Int,
    )

    // (opener, closer) pairs. ASCII `'` is deliberately NOT a quote pair so
    // English apostrophes inside words ("don't") don't open dialogue.
    private val quotePairs = listOf(
        '“' to '”',   // " "
        '‘' to '’',   // ' '
        '「' to '」',   // 「」
        '『' to '』',   // 『』
        '"' to '"',
    )
    private val openers: Set<Char> = quotePairs.map { it.first }.toSet()

    private fun closerFor(opener: Char): Char =
        quotePairs.firstOrNull { it.first == opener }?.second ?: opener

    /**
     * Speech verbs, longest first. Longest-first matters: a name is matched
     * non-greedily, so listing `喊道` before `喊` stops the name from absorbing
     * the verb characters (`小红喊道` → name 小红 + verb 喊道, not 小红喊 + 道).
     */
    private val speechVerbs = listOf(
        "自言自语", "破口大骂", "小声说道", "大声说道", "轻声说道", "低声说道", "喃喃说道",
        "厉声说道", "温柔地说", "缓缓说道", "开口说", "回答道", "急忙说",
        "解释", "警告", "提醒", "回答", "回应", "补充", "嘟囔", "嘀咕", "嚷嚷", "念叨",
        "沉声道", "低声道", "轻声道", "柔声道", "温声道", "冷冷道", "急道", "暗道",
        "怒道", "叹道", "叫道", "喝道", "哭道", "笑道", "说道", "问道", "答道", "喊道",
        "小声说", "大声说", "轻声说", "低声说", "笑着说", "笑说", "慢慢说", "解释说",
        "说", "喊", "问", "答", "叫", "骂", "叹", "唱", "吟", "念", "讲",
    ).sortedByDescending { it.length }

    private val verbPattern = speechVerbs.joinToString("|")
    // Name = CJK letters/digits, but never containing the common function
    // words that separate a name from its verb (又/也/便/就/才/还/都/只/却),
    // so `林晚又低声道` can't be captured as a bogus speaker "林晚又". The
    // intersection `[...&&[^...]]` applies the exclusion to every name char.
    private val nameChar = "[\\u4e00-\\u9fffA-Za-z0-9&&[^又也便就才还都只却]]"
    private val namePattern = "$nameChar$nameChar{0,11}?"

    /**
     * Chinese attribution BEFORE a quote: `名字(说道|说|…)：` ending right at
     * the opening quote.
     */
    private val attributionBefore = Regex("($namePattern)($verbPattern)\\s*[：:，,]?\\s*$")

    /**
     * English attribution AFTER a quote: `"…" said Alice.` / `"…", Alice said.`
     * Names must start with an uppercase letter — a strong signal for English
     * proper nouns and it stops the greedy name from eating the next sentence.
     */
    private val englishAfter = Regex(
        "\\s*(?:" +
            "(said|says|replied|asked|whispered|shouted|cried|answered|exclaimed|murmured)\\s+([A-Z][A-Za-z]+)" +
            "|([A-Z][A-Za-z]+)\\s+(said|says|replied|asked|whispered|shouted|cried|answered|exclaimed)" +
            ")"
    )

    /** Chinese attribution AFTER a quote: `」小明说道。` */
    private val chineseAfter = Regex("($namePattern)($verbPattern)\\s*[。.，,!！?？]?")

    /**
     * Words that are not character names: pronouns resolve to whoever is
     * speaking, and group/descriptor words refer to no single recurring role.
     * Attributed to any of these → narrator voice.
     */
    private val genericExact = setOf(
        "他", "她", "我", "你", "我们", "你们", "他们", "她们", "自己", "对方", "每个人",
    )
    private val genericSuffix = listOf(
        "有人", "男人", "女人", "的人", "众人", "人群", "路人", "旁人", "他人", "别人", "那人",
    )

    // How far to look before an opening quote for attribution.
    private const val BEFORE_WINDOW = 28

    fun split(text: String): List<Segment> {
        val segments = ArrayList<Segment>()
        var narratorStart = 0
        var i = 0
        val n = text.length
        while (i < n) {
            val c = text[i]
            if (c in openers) {
                val closePos = text.indexOf(closerFor(c), i + 1)
                if (closePos > i) {
                    val narration = text.substring(narratorStart, i)
                    if (narration.isNotBlank()) {
                        segments.add(Segment(null, false, narration, narratorStart))
                    }
                    val quoted = text.substring(i + 1, closePos)
                    if (quoted.isNotBlank()) {
                        segments.add(Segment(attributionFor(text, i, closePos), true, quoted, i + 1))
                    }
                    narratorStart = closePos + 1
                    i = closePos + 1
                    continue
                }
            }
            i++
        }
        val tail = text.substring(narratorStart)
        if (tail.isNotBlank()) {
            segments.add(Segment(null, false, tail, narratorStart))
        }
        return segments
    }

    /** Try attribution before the quote, then after it. */
    private fun attributionFor(text: String, openPos: Int, closePos: Int): String? {
        val beforeWindow = text.substring(maxOf(0, openPos - BEFORE_WINDOW), openPos)
        val before = attributionBefore.find(beforeWindow)?.groupValues?.get(1)?.trim()
        if (!before.isNullOrBlank()) return normalizeSpeaker(before)

        val afterWindow = text.substring(closePos + 1, minOf(text.length, closePos + 1 + 32))
        val en = englishAfter.find(afterWindow)
        if (en != null) {
            val name = en.groupValues[2].takeIf { it.isNotBlank() } ?: en.groupValues[3]
            if (name.isNotBlank()) return normalizeSpeaker(name)
        }
        val zh = chineseAfter.find(afterWindow)?.groupValues?.get(1)?.trim()
        if (!zh.isNullOrBlank()) return normalizeSpeaker(zh)
        return null
    }

    private fun normalizeSpeaker(s: String): String? {
        val t = s.trim().trimEnd('。', '.', '，', ',', '！', '!', '？', '?', '：', ':')
        if (t.isBlank()) return null
        if (t in genericExact) return null
        if (genericSuffix.any { t.endsWith(it) }) return null
        if (t.contains('着')) return null
        return t
    }
}
