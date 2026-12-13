package com.fullreader.app.tts

/**
 * Converts raw book text into something an Android TTS engine reads
 * naturally. Pure Kotlin, no Android APIs — this only ever touches
 * [Utterance.spokenText] (see [AloudBuilder]); the original [Utterance.text]
 * used for on-screen highlighting is never modified, so anything done here
 * is purely about how the line SOUNDS, never how it LOOKS.
 *
 * That distinction matters a lot for the polyphone (多音字) table below:
 * Android's TextToSpeech has no reliable cross-engine phoneme API, so the
 * only lever available is literal character substitution — replacing an
 * ambiguous character with a different, same-pronunciation character the
 * engine is more likely to read correctly by default. Since the substitute
 * is only ever spoken and never shown, an odd-looking stand-in (银行 → 银航)
 * is perfectly fine as long as it is pronounced right. The table only
 * includes entries where a genuinely unambiguous homophone exists — many
 * classic polyphone characters (得/了/单/藏/落/处/数, 便宜) are deliberately
 * left untouched because their correct reading depends on context a regex
 * can't reliably resolve, and guessing wrong would make the audio worse,
 * not better. See [WORD_POLYPHONE_FIXES] for the full reasoning per entry.
 *
 * Pipeline, in order (each stage only ever narrows what later stages see):
 * 1. Strip URLs / emails.
 * 2. Drop decorative separator runs (=====, ～～～, box-drawing, …).
 * 3. Collapse repeated terminal punctuation (！！！！ → ！).
 * 4. `#123` → `123号` (a meaningful use); bare `#` is dropped.
 * 5. `~` between two numbers → 到.
 * 6. Simple symbol → word substitutions (&, @, ℃).
 * 7. Numbers → Chinese, in most-specific-first order: %, decimals, years,
 *    `第N章`-style ordinals, very long digit runs (phone numbers / IDs,
 *    read digit-by-digit), then any remaining plain quantity.
 * 8. Collapse whitespace; drop spaces sitting between two CJK characters.
 * 9. Apply the polyphone correction table.
 *
 * Every stage only removes/replaces the exact thing it targets and never
 * reintroduces a pattern an earlier stage looked for, which is what makes
 * the whole pipeline idempotent — `normalize(normalize(x)) == normalize(x)`.
 */
object TextNormalizer {

    // --- Junk / punctuation -----------------------------------------------

    private val urlRegex = Regex(
        "(https?://[^\\s\u4e00-\u9fff，。！？；：、]+|www\\.[^\\s\u4e00-\u9fff，。！？；：、]+)"
    )
    private val emailRegex = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")

    /**
     * Decorative separators — box-drawing borders, `=====`, `*  *  *` scene
     * breaks, `～～～`, `＿＿＿`, `※※※` — read out character by character by a
     * naive TTS. They carry no content, so they're dropped entirely rather
     * than collapsed. \u2500-\u257F is the Unicode box-drawing block.
     */
    private val junkRunRegex = Regex(
        "([=\\-~*＿_※·•▪▫★☆〜～\u2500-\u257F])(?:\\s*\\1){2,}"
    )

    /**
     * Repeated *expressive* punctuation (！！！！ / ？？？？), unlike the
     * decorative runs above, still carries meaning (emphasis) — collapsed to
     * one instance rather than dropped, so the pause/intonation cue survives.
     */
    private val repeatedPunctRegex = Regex("([！!？?。，,；;：:])\\1{2,}")

    // --- Symbols -------------------------------------------------------

    private val hashDigitsRegex = Regex("#(\\d+)")
    private val tildeBetweenDigitsRegex = Regex("(?<=\\d)~(?=\\d)")

    // --- Numbers ---------------------------------------------------------

    private val percentRegex = Regex("(\\d+(?:\\.\\d+)?)%")
    private val decimalRegex = Regex("(\\d+)\\.(\\d+)")
    private val yearRegex = Regex("(?<!\\d)(\\d{4})年(?!\\d)")
    private val chapterRegex = Regex("第(\\d+)(章|回|节|卷|幕|集|篇|部)")
    private val longDigitRunRegex = Regex("\\d{9,}")
    private val genericDigitRunRegex = Regex("\\d+")

    /** 〇 (not 零) is the conventional digit for "read one digit at a time" contexts: years, phone numbers, IDs. */
    private const val DIGIT_BY_DIGIT_CHARS = "〇一二三四五六七八九"

    /** 零 is the conventional placeholder inside a normally-read cardinal number, e.g. 一百零五. */
    private const val CARDINAL_DIGIT_CHARS = "零一二三四五六七八九"
    private val SMALL_UNITS = arrayOf("", "十", "百", "千")

    // --- Whitespace ------------------------------------------------------

    private val whitespaceRunRegex = Regex("[\\s\u3000]+")
    private val spaceBetweenCjkRegex = Regex("(?<=[\u4e00-\u9fff]) (?=[\u4e00-\u9fff])")

    // --- Polyphone table ---------------------------------------------------

    /**
     * 地 used adverbially (慢慢地/轻声地/…) and 的 are both read "de" — this is
     * the single safest, best-established fix in this whole file, because it
     * doesn't rely on guessing a homophone character: 的 already means
     * exactly this "de" sound. Restricted to a curated list of common
     * reduplicated-adverb + 地 combinations so it never touches 地 used as
     * "place" (地方/大地), which reads "dì" and must NOT be rewritten.
     */
    private val ADVERBIAL_DE_WORDS = listOf(
        "慢慢地" to "慢慢的", "轻轻地" to "轻轻的", "静静地" to "静静的", "悄悄地" to "悄悄的",
        "渐渐地" to "渐渐的", "默默地" to "默默的", "缓缓地" to "缓缓的", "微微地" to "微微的",
        "深深地" to "深深的", "久久地" to "久久的", "紧紧地" to "紧紧的", "牢牢地" to "牢牢的",
        "淡淡地" to "淡淡的", "轻声地" to "轻声的", "柔声地" to "柔声的", "冷冷地" to "冷冷的",
        "呆呆地" to "呆呆的", "死死地" to "死死的", "狠狠地" to "狠狠的", "好好地" to "好好的",
        "偷偷地" to "偷偷的", "猛地" to "猛的",
    )

    /**
     * Word-level homophone fixes for the classic Chinese TTS polyphone traps
     * (see file KDoc for the "why literal substitution" rationale). Each
     * entry swaps ONE ambiguous character for a same-pronunciation character
     * that has only one common reading, so the engine can't get it wrong —
     * e.g. 重复 (chóngfù) → 崇复: 崇 is unambiguously "chóng", unlike 重 which
     * defaults to "zhòng" (as in 重量) on most engines.
     *
     * Only whole words are matched (never a bare polyphone character alone),
     * because the correct reading is a property of the WORD, not the
     * character — 重 is "zhòng" in 重量 but "chóng" in 重复.
     */
    private val WORD_POLYPHONE_FIXES = listOf(
        // 重 zhòng (重量) vs chóng (重复/重新/重逢).
        "重复" to "崇复", "重新" to "崇新", "重逢" to "崇逢",
        // 行 xíng (行走/一行人, already the common default) vs háng (银行/行情).
        "银行" to "银航", "行长" to "航长", "行情" to "航情",
        // 长 cháng (长短) vs zhǎng (长大).
        "长大" to "涨大",
        // 还 hái (还是, already the common default) vs huán (归还).
        "归还" to "归环",
        // 相 xiāng (互相, already the common default) vs xiàng (相貌/照相).
        "相貌" to "像貌", "照相" to "照像",
        // 都 dōu (都是, already the common default) vs dū (首都/都城).
        "首都" to "首督", "都城" to "督城",
        // 差 chà (差劲, already the common default) vs chāi (出差).
        "出差" to "出拆",
        // 血 xuè (literary default) vs colloquial xiě (流血/吐血).
        "流血" to "流写", "吐血" to "吐写",
        // 曲 qū (弯曲, already the common default) vs qǔ (歌曲).
        "歌曲" to "歌取",
        // 少 shǎo (少量, already the common default) vs shào (少年/少女).
        "少年" to "绍年", "少女" to "绍女",
        // 空 kōng (空虚, already the common default) vs kòng (有空/空闲).
        "有空" to "有控", "空闲" to "控闲",
        // 尽 jìn (尽力, already the common default) vs jǐn (尽管).
        "尽管" to "仅管",
        // 当 dāng (当然, already the common default) vs dàng (当铺).
        "当铺" to "档铺",
        // 应 yīng (应该, already the common default) vs yìng (反应) — 映 shares the yìng reading.
        "反应" to "反映",
        // 中 zhōng (中间, already the common default) vs zhòng (中奖/中毒).
        "中奖" to "众奖", "中毒" to "众毒",
        // 挑 tiāo (挑选, already the common default) vs tiǎo (挑衅/挑逗).
        "挑衅" to "佻衅", "挑逗" to "佻逗",
        // 载 zài (装载, already the common default) vs zǎi (记载).
        "记载" to "记宰",
        // 传 chuán (传说, already the common default) vs zhuàn (自传/列传).
        "自传" to "自撰", "列传" to "列撰",
    )

    private val POLYPHONE_TABLE: List<Pair<String, String>> =
        (ADVERBIAL_DE_WORDS + WORD_POLYPHONE_FIXES).sortedByDescending { it.first.length }

    /**
     * Normalizes [text] for speech: drops junk symbols, spells out numbers,
     * strips URLs/emails, and applies the polyphone table. Never throws —
     * any unexpected failure falls back to a plain trim of the input. Blank
     * input returns "". Idempotent: `normalize(normalize(x)) == normalize(x)`.
     */
    fun normalize(text: String): String {
        if (text.isBlank()) return ""
        return try {
            var r = text
            r = stripUrlsAndEmails(r)
            r = dropJunkRuns(r)
            r = collapseRepeatedPunctuation(r)
            r = handleHash(r)
            r = handleTildeRange(r)
            r = handleSimpleSymbols(r)
            r = convertNumbers(r)
            r = collapseWhitespace(r)
            r = applyPolyphoneFixes(r)
            r.trim()
        } catch (e: Exception) {
            text.trim()
        }
    }

    private fun stripUrlsAndEmails(s: String): String =
        s.replace(urlRegex, "").replace(emailRegex, "")

    private fun dropJunkRuns(s: String): String = junkRunRegex.replace(s, "")

    private fun collapseRepeatedPunctuation(s: String): String = repeatedPunctRegex.replace(s, "$1")

    /** `#3` → `3号` (a meaningful, numbered reference); any other `#` is just noise. */
    private fun handleHash(s: String): String = hashDigitsRegex.replace(s, "$1号").replace("#", "")

    /** `3~5` → `3到5` (converted further by [convertNumbers]). */
    private fun handleTildeRange(s: String): String = tildeBetweenDigitsRegex.replace(s, "到")

    private fun handleSimpleSymbols(s: String): String =
        s.replace("&", "和").replace("@", "艾特").replace("℃", "摄氏度")

    private fun convertNumbers(input: String): String {
        var r = input
        r = percentRegex.replace(r) { m -> "百分之" + numberBodyFor(m.groupValues[1]) }
        r = decimalRegex.replace(r) { m -> decimalToChinese(m.groupValues[1], m.groupValues[2]) }
        r = yearRegex.replace(r) { m -> digitByDigit(m.groupValues[1]) + "年" }
        r = chapterRegex.replace(r) { m -> "第" + intToChinese(m.groupValues[1].toLongOrNull() ?: 0L) + m.groupValues[2] }
        r = longDigitRunRegex.replace(r) { m -> digitByDigit(m.value) }
        r = genericDigitRunRegex.replace(r) { m -> convertGenericDigits(m.value) }
        return r
    }

    private fun collapseWhitespace(s: String): String {
        val collapsed = whitespaceRunRegex.replace(s, " ")
        return spaceBetweenCjkRegex.replace(collapsed, "").trim()
    }

    private fun applyPolyphoneFixes(s: String): String {
        var r = s
        for ((from, to) in POLYPHONE_TABLE) {
            if (r.contains(from)) r = r.replace(from, to)
        }
        return r
    }

    // --- Number → Chinese conversion --------------------------------------

    private fun numberBodyFor(numStr: String): String =
        if (numStr.contains('.')) {
            val parts = numStr.split('.', limit = 2)
            decimalToChinese(parts[0], parts.getOrElse(1) { "0" })
        } else {
            intToChinese(numStr.toLongOrNull() ?: 0L)
        }

    private fun decimalToChinese(intPart: String, fracPart: String): String {
        val intChinese = if (intPart.isEmpty()) "零" else intToChinese(intPart.toLongOrNull() ?: 0L)
        return intChinese + "点" + digitByDigit(fracPart)
    }

    /**
     * A run with a leading zero (e.g. `007`, `0755`) is a code, not a
     * quantity — a real quantity never has a leading zero — so it's read
     * digit-by-digit instead of as a cardinal number.
     */
    private fun convertGenericDigits(numStr: String): String =
        if (numStr.length > 1 && numStr[0] == '0') digitByDigit(numStr) else intToChinese(numStr.toLongOrNull() ?: 0L)

    private fun digitByDigit(digits: String): String = buildString {
        for (c in digits) {
            val d = c - '0'
            append(if (d in 0..9) DIGIT_BY_DIGIT_CHARS[d] else c)
        }
    }

    /** Cardinal Chinese reading of 0..99,999,999, with correct 零 elision (105 → 一百零五, 1000 → 一千, 10000 → 一万). */
    private fun intToChinese(n: Long): String {
        if (n <= 0L) return "零"
        val wan = n / 10000L
        val rest = (n % 10000L).toInt()
        return if (wan == 0L) {
            convertUnder10000(rest, isLeadingGroup = true)
        } else {
            val wanPart = convertUnder10000(wan.toInt(), isLeadingGroup = true)
            val restPart = when {
                rest == 0 -> ""
                // A rest below 1000 is missing its thousands digit, so the
                // elided zero must be spoken explicitly: 10015 → 一万零一十五.
                rest < 1000 -> "零" + convertUnder10000(rest, isLeadingGroup = false)
                else -> convertUnder10000(rest, isLeadingGroup = false)
            }
            wanPart + "万" + restPart
        }
    }

    /**
     * Converts a 0..9999 group. [isLeadingGroup] controls the "一十" → "十"
     * elision (15 → 十五, not 一十五) — that simplification only applies when
     * this group opens the whole number; a low group following a 万 part
     * must keep the full "一十" (10015 → 一万零一十五, not 一万零十五).
     */
    private fun convertUnder10000(num: Int, isLeadingGroup: Boolean): String {
        if (num == 0) return ""
        val s = num.toString()
        val len = s.length
        val sb = StringBuilder()
        var pendingZero = false
        for (i in 0 until len) {
            val d = s[i] - '0'
            val unitIndex = len - i - 1
            if (d == 0) {
                pendingZero = true
                continue
            }
            if (pendingZero) {
                sb.append('零')
                pendingZero = false
            }
            sb.append(CARDINAL_DIGIT_CHARS[d])
            if (unitIndex > 0) sb.append(SMALL_UNITS[unitIndex])
        }
        var result = sb.toString()
        if (isLeadingGroup && result.startsWith("一十")) {
            result = result.substring(1)
        }
        return result
    }
}
