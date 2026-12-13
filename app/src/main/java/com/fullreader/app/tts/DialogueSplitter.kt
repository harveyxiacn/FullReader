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
        /** Only the speech tag attached to this quote, e.g. 低声说 or whispered. */
        val deliveryTag: String = "",
        /** A complete, stand-alone speech cue in the source, including its punctuation. */
        val cueRange: IntRange? = null,
    )

    private data class Attribution(val speaker: String?, val tag: String, val range: IntRange? = null)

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
        "轻声问道", "低声问道", "小声问道", "沉声问道", "笑着问道", "开口问道", "冷声问道",
        "轻声问", "低声问", "小声问", "沉声问", "笑着问", "反问道", "追问道", "疑惑道",
        "缓缓道", "淡淡道", "冷声道", "轻笑道", "急忙道", "开口道", "接着道", "继续道",
        "解释道", "补充道", "提醒道", "吩咐道", "惊讶道", "惊呼道", "大声道", "小声道",
        "低喝道", "大喝道", "厉声道", "喃喃道", "轻叹道", "长叹道", "喝问道",
        "摇头道", "点头道", "摇头说道", "点头说道", "开口说道", "接着说", "继续说", "回答说",
        "解释", "警告", "提醒", "回答", "回应", "补充", "嘟囔", "嘀咕", "嚷嚷", "念叨",
        "沉声道", "低声道", "轻声道", "柔声道", "温声道", "冷冷道", "急道", "暗道",
        "怒喝道", "怒吼道", "厉声喝道", "哽咽着说", "哽咽道", "苦笑道", "冷笑道", "惊呼",
        "怒道", "叹道", "叫道", "喝道", "哭道", "笑道", "说道", "问道", "答道", "喊道",
        "小声说", "大声说", "轻声说", "低声说", "笑着说", "笑说", "慢慢说", "解释说",
        "说", "喊", "问", "答", "叫", "骂", "叹", "唱", "吟", "念", "讲", "道",
    ).sortedByDescending { it.length }

    private val verbPattern = speechVerbs.joinToString("|")
    // Name = CJK letters/digits, but never containing the common function
    // words that separate a name from its verb (又/也/便/就/才/还/都/只/却),
    // so `林晚又低声道` can't be captured as a bogus speaker "林晚又". The
    // intersection `[...&&[^...]]` applies the exclusion to every name char.
    private val nameChar = "[\\u4e00-\\u9fffA-Za-z0-9&&[^又也便就才还都只却]]"
    private val namePattern = "$nameChar$nameChar{0,11}?"
    private val namedDirection = "($namePattern)(?:又|也|便|就|才|还|却)?($verbPattern)"

    /**
     * Chinese attribution BEFORE a quote: `名字(说道|说|…)：` ending right at
     * the opening quote.
     */
    private val attributionBefore = Regex("$namedDirection\\s*[：:，,]?\\s*$")
    // Directions that can be acted without losing story information. A warning,
    // an explanation, singing or a sigh may convey more than a change of tone.
    private val performable = setOf(
        "说", "问", "答", "道", "说道", "问道", "答道", "回答道", "回答",
        "轻声问", "小声问", "低声问", "轻声问道", "小声问道", "低声问道", "笑着问", "笑着问道",
        "小声说道", "轻声说道", "低声说道", "温柔地说", "大声说道",
        "轻声道", "低声道", "柔声道", "小声说", "轻声说", "低声说", "大声说",
        "笑道", "笑着说", "笑说", "惊呼", "喊道", "怒道", "怒喝道", "怒吼道", "哭道",
    )
    private const val CLAUSE_END = "。，！？；：.!?,;:"
    // A short action is easily mistaken for part of a 3–4 character name.
    // Keep these cues audible; the verb can still direct the actor.
    private val actionSuffixes = listOf(
        "点头", "摇头", "回头", "抬头", "低头", "扭头", "转头", "转身", "起身", "皱眉",
        "摆手", "挥手", "叹气", "开口", "一笑", "笑笑", "笑", "忙", "忽然", "突然",
    )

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
    private val chineseAfter = Regex("$namedDirection(?=[\\s。.，,!！?？]|$)\\s*[。.，,!！?？]?")

    /**
     * Words that are not character names: pronouns resolve to whoever is
     * speaking, and group/descriptor words refer to no single recurring role.
     * Attributed to any of these → narrator voice.
     */
    private val genericExact = setOf(
        "他", "她", "我", "你", "我们", "你们", "他们", "她们", "自己", "对方", "每个人",
        "大家", "两人", "二人", "一人", "一方", "某人", "此人", "那个人", "这个人", "众人",
        "不禁", "忍不住", "连忙", "忽然", "突然", "接着", "然后", "只听", "低声", "轻声",
        "大声", "小声", "笑着", "淡淡", "摇头", "点头", "回头", "抬头", "开口", "略一沉吟",
    )
    private val genericSuffix = listOf(
        "有人", "男人", "女人", "的人", "众人", "人群", "路人", "旁人", "他人", "别人", "那人",
    )

    // How far to look before an opening quote for attribution.
    private const val BEFORE_WINDOW = 28

    // A bare 道 is common in fiction but also ends nouns and verbs such as
    // 街道、写道 or 知道. For this form require both a name-like start and
    // unambiguous punctuation. Longer, explicit directions do not need it.
    private const val NAME_STARTS =
        "赵钱孙李周吴郑王冯陈褚卫蒋沈韩杨朱秦尤许何吕施张孔曹严华金魏陶姜戚谢邹喻柏水窦章" +
        "云苏潘葛范彭鲁韦马苗方俞任袁柳唐罗薛伍余米贝顾孟黄萧尹姚邵湛汪祁毛禹狄明臧计伏成" +
        "戴宋庞熊舒屈项祝董梁杜阮蓝闵席季贾路江童颜郭梅盛林钟徐邱骆高夏蔡田胡霍虞万支柯" +
        "管卢莫经房裘缪干解应宗丁宣邓单杭洪包诸左石崔吉龚程邢滑裴陆荣翁荀羊甄曲封芮储靳" +
        "焦牧归侯全司黎薄印白怀卓蔺屠蒙乔郁胥苍双闻党翟谭贡姬申扶堵冉宰雍桑寿通燕温庄晏" +
        "阎慕连茹习艾容向古易慎戈廖终居衡步都耿满弘匡文寇广欧沃利越隆师巩聂晁冷辛简饶曾" +
        "沙关游权岳帅段龙叶肖刘冉凌楚池景傅洛风南安宁清沈程墨楚凌阿小老"
    private const val NON_SPEECH_DAO = "知识写报街通味轨渠山赛正国城公铁巷过河难想听猜看见提修大小隧"

    private fun canUseDao(name: String, match: MatchResult): Boolean {
        if (name.length !in 2..4 || name.any { it !in '\u4e00'..'\u9fff' }) return false
        if (name.first() !in NAME_STARTS || name.last() in NON_SPEECH_DAO) return false
        return match.value.trimEnd().last() in "：:，,。.！!？?"
    }

    /** Keep a quote crossing the normal chunk boundary together, within a hard cap. */
    fun chunkEnd(text: String, start: Int, limit: Int, hardLimit: Int): Int {
        var i = start
        while (i < limit) {
            val c = text[i]
            if (c == '\n') return i
            if (c in openers) {
                val closer = closerFor(c)
                var end = i + 1
                while (end < hardLimit && text[end] != '\n' && text[end] != closer) end++
                if (end >= hardLimit || text[end] != closer) return minOf(end, limit)
                if (end >= limit) {
                    // Keep a possible trailing direction, e.g. ”林晚低声说。
                    val tail = text.substring(end + 1, minOf(hardLimit, end + 33)).substringBefore('\n')
                    return end + 1 + (chineseAfter.matchAt(tail, 0)?.value?.length ?: 0)
                }
                i = end
            }
            i++
        }
        return limit
    }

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
                        val tag = attributionFor(text, i, closePos)
                        segments.add(Segment(tag?.speaker, true, quoted, i + 1, tag?.tag.orEmpty(), tag?.range))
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
    private fun attributionFor(text: String, openPos: Int, closePos: Int): Attribution? {
        val windowStart = maxOf(0, openPos - BEFORE_WINDOW)
        val beforeWindow = text.substring(windowStart, openPos)
        attributionBefore.find(beforeWindow)?.let {
            val start = windowStart + it.range.first
            val left = text.getOrNull(start - 1)
            // Never promote a suffix from the middle of an action to a name.
            if (left == null || left.isWhitespace() || left in CLAUSE_END || quotePairs.any { pair -> pair.second == left }) {
                return chineseAttribution(it, start)
            }
        }

        var afterStart = closePos + 1
        while (afterStart < text.length && (text[afterStart].isWhitespace() || text[afterStart] in ",，")) afterStart++
        val afterWindow = text.substring(afterStart, minOf(text.length, afterStart + 32))
        val en = englishAfter.matchAt(afterWindow, 0)
        if (en != null) {
            val name = en.groupValues[2].takeIf { it.isNotBlank() } ?: en.groupValues[3]
            return Attribution(normalizeSpeaker(name), en.groupValues[1].ifBlank { en.groupValues[4] })
        }
        chineseAfter.matchAt(afterWindow, 0)?.let {
            val end = afterStart + it.value.length
            val last = it.value.trimEnd().last()
            if (end < text.length && last !in CLAUSE_END) return null
            // “等等，”林晚说，“还有一件事。” is one turn. A colon, in
            // contrast, introduces a different turn and must not attach here.
            val attribution = chineseAttribution(it, afterStart)
            if (last in "，,") {
                var following = end
                while (following < text.length && text[following].isWhitespace()) following++
                // Keep the subject of a following action: ”林晚说，转身离开。
                if (text.getOrNull(following) !in openers) return attribution.copy(range = null)
                if (text[closePos - 1] !in "，,") return null
            }
            return attribution
        }
        return null
    }

    private fun chineseAttribution(match: MatchResult, start: Int): Attribution {
        val raw = match.groupValues[1]
        val tag = match.groupValues[2]
        // A preceding action may end in a comma followed by a direction
        // without a subject. Act it without inventing a character named 低声.
        val direction = raw + tag
        if (direction in speechVerbs) return Attribution(null, direction)
        val action = actionSuffixes.firstOrNull { raw.length >= it.length + 2 && raw.endsWith(it) }
        val name = if (action == null) raw else raw.removeSuffix(action)
        if (tag == "道" && !canUseDao(name, match)) return Attribution(null, "")
        val speaker = normalizeSpeaker(name)
        val removable = action == null && speaker != null && speaker.length in 2..4 && tag in performable &&
            match.value.startsWith(direction) &&
            speaker.all { it in '\u4e00'..'\u9fff' }
        return Attribution(speaker, tag, if (removable) start until start + match.value.length else null)
    }

    private fun normalizeSpeaker(s: String): String? {
        val t = s.trim().trimEnd('。', '.', '，', ',', '！', '!', '？', '?', '：', ':')
        if (t.isBlank()) return null
        if (t in genericExact) return null
        if (genericSuffix.any { t.endsWith(it) }) return null
        if (t.all { it in '\u4e00'..'\u9fff' } && (t.length !in 2..4 ||
                t.any { it in "着把被向对跟朝将从" } || t.startsWith("据") ||
                t.startsWith("他") || t.startsWith("她") || t.startsWith("我"))) return null
        return t
    }
}
