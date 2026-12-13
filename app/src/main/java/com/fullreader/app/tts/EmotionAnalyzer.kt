package com.fullreader.app.tts

/**
 * Assigns an emotional style to an utterance based on cue words and
 * punctuation. Purely heuristic — good enough to make Android TTS sound
 * alive without a real NLP model.
 *
 * Priority: ANGRY > EXCITED > HAPPY > SAD > GENTLE. That ordering keeps the
 * loud/energetic emotions from being masked by quieter ones when a line
 * mixes cues (e.g. 「你给我滚开！」他气得发抖 — both anger and excitement cues
 * appear; anger wins because it drives the loudest delivery).
 *
 * ### Weighting
 * Not all cues are equally trustworthy. A 4-char idiom (火冒三丈) is almost
 * never used for anything but its literal emotion, so it scores 3. A 2-3
 * char word (愤怒/怒吼) scores 2. A bare single character (怒/骂) is the
 * weakest signal — lots of unrelated words contain it — so it scores 1.
 * [scoreFor] derives the score purely from cue length, so the word lists
 * below don't need to spell out a score per entry.
 *
 * ### False friends / negative context
 * Some short cues are ambiguous: 气 alone is a fine anger signal (生气) but
 * also shows up in totally neutral words (天气, 客气, 语气). 笑 alone reads
 * as happy, but 冷笑/苦笑/嘲笑 are cold or bitter, not joyful — the opposite
 * emotion. Rather than a separate "scan negatives, mask, then scan again"
 * pass, both problems are solved by the matcher itself: every false friend
 * (天气, 客气, 冷笑, 苦笑, …) is inserted into the SAME trie as its own
 * (longer) entry, tagged with its true emotion — NEUTRAL for the truly
 * meaningless ones, the correct opposite emotion for 冷笑-style words. Since
 * the matcher always takes the longest match at a position and then
 * *consumes* that whole span, `天气` wins over the bare `气` that would
 * otherwise have matched one character later, and the generic single-char
 * entry never gets a chance to fire. This is behaviorally identical to
 * "mask the negative phrase, then run the generic pass" but costs nothing
 * extra: it falls out of the single trie pass for free.
 *
 * ### Performance
 * The previous implementation ran one `indexOf` scan per keyword per
 * sentence (~150 scans, each O(text length)) — effectively O(words ×
 * length) per sentence. [scan] instead builds one trie of every cue word
 * across every emotion ONCE ([trie], `by lazy`), then walks the input text
 * exactly once. At each position it follows the trie as far as it can and
 * keeps the deepest node marked as a complete word (longest match wins),
 * emits that hit, and jumps the scan position past the matched span so
 * `火冒三丈` cannot also separately score `火` or `怒`.
 */
object EmotionAnalyzer {

    /** The neutral reference style (multipliers are all 1.0). */
    val NEUTRAL: EmotionStyle = EmotionStyle(Emotion.NEUTRAL, 1.0f, 1.0f, 1.0f, pauseAfterMs = 120)

    // --- Cue word lists -----------------------------------------------
    // Score is derived purely from string length (see scoreFor); these
    // lists just enumerate the words, mixing idioms/words/single chars.

    private val angryCues = listOf(
        // 4+ char idioms.
        "火冒三丈", "暴跳如雷", "怒不可遏", "气急败坏", "咬牙切齿", "大发雷霆", "怒火中烧",
        "勃然大怒", "雷霆大怒", "怒气冲冲", "怒发冲冠", "义愤填膺", "恨之入骨", "破口大骂",
        // 皮笑肉不笑 is a sneer, not real joy — same family as 冷笑/讥笑.
        "皮笑肉不笑",
        // 2-3 char words.
        "愤怒", "愤然", "怒吼", "生气", "大怒", "怒斥", "恼怒", "恼火", "厉声", "沉声",
        "嘲讽", "斥责", "咆哮", "恨恨", "冷冷",
        // Cold/mocking "smiles" that read as anger/contempt, not happiness.
        "冷笑", "狞笑", "讥笑", "嘲笑",
        // Bare single chars — weakest signal, only kept where the char is
        // rarely part of an unrelated neutral word once the false-friend
        // veto entries below win the longer match.
        "骂", "吼", "嚷", "怒", "愤", "恼", "斥", "气",
    )

    private val sadCues = listOf(
        "泪流满面", "嚎啕大哭", "泣不成声", "悲从中来", "肝肠寸断", "心如刀绞", "痛不欲生",
        "潸然泪下", "泪如雨下", "声泪俱下", "伤心欲绝", "黯然神伤",
        "哽咽", "抽泣", "呜咽", "悲伤", "难过", "伤心", "心碎", "黯然",
        // Bitter/forced "smiles" — sad, not happy.
        "苦笑", "惨笑", "干笑",
        "凄", "哀", "叹", "悲", "泣", "哭", "泪",
    )

    private val happyCues = listOf(
        "眉开眼笑", "喜笑颜开", "心花怒放", "兴高采烈", "乐不可支", "开怀大笑", "喜上眉梢",
        "笑逐颜开", "欣喜若狂", "眉飞色舞", "喜出望外", "哈哈大笑", "笑容满面",
        "太好了", "好极了", "棒极了", "有意思",
        "高兴", "开心", "欢喜", "欢快", "愉悦", "微笑", "笑着", "咯咯", "哈哈", "嘻嘻",
        "不错", "大笑", "太棒", "真棒",
        "笑", "喜", "乐",
    )

    private val excitedCues = listOf(
        "欢呼雀跃", "一蹦三尺", "激动不已", "热血沸腾", "欣喜万分",
        "惊呼", "激动", "兴奋", "大喊", "高声", "迫不及待", "尖叫", "大声",
        "喊", "叫", "惊", "蹦",
    )

    private val gentleCues = listOf(
        "轻声细语",
        "轻声", "低声", "温柔", "柔和", "细语", "呢喃", "悄声", "耳语", "悄悄",
        "柔声", "温声", "低低", "喃喃",
    )

    /**
     * False friends that must NOT feed an emotion just because they contain
     * a generic cue character. Mapped to NEUTRAL so they win the longest
     * match (see class doc) and are consumed without scoring anything.
     */
    private val neutralVetoCues = listOf(
        "天气", "客气", "气息", "力气", "香气", "语气", "口气", "一口气", "气氛",
    )

    // --- Trie ------------------------------------------------------------

    /** One cue: which emotion it signals and how strongly (see [scoreFor]). */
    private data class Cue(val emotion: Emotion, val score: Int)

    private class TrieNode {
        val children = HashMap<Char, TrieNode>()
        var cue: Cue? = null
    }

    private fun scoreFor(length: Int): Int = when {
        length <= 1 -> 1
        length <= 3 -> 2
        else -> 3
    }

    private fun TrieNode.insert(word: String, emotion: Emotion) {
        var node = this
        for (c in word) {
            node = node.children.getOrPut(c) { TrieNode() }
        }
        node.cue = Cue(emotion, scoreFor(word.length))
    }

    /** Built once, reused for every `analyze`/`classify` call. */
    private val trie: TrieNode by lazy {
        val root = TrieNode()
        fun addAll(words: List<String>, emotion: Emotion) {
            for (w in words) root.insert(w, emotion)
        }
        addAll(angryCues, Emotion.ANGRY)
        addAll(sadCues, Emotion.SAD)
        addAll(happyCues, Emotion.HAPPY)
        addAll(excitedCues, Emotion.EXCITED)
        addAll(gentleCues, Emotion.GENTLE)
        addAll(neutralVetoCues, Emotion.NEUTRAL)
        root
    }

    /**
     * Single pass over [text]: at every position, follow the trie as far as
     * possible and remember the deepest complete-word node seen (longest
     * match). On a hit, the scan jumps past the whole matched span so a
     * long idiom isn't also counted for its substrings; on a miss it just
     * advances one char.
     */
    private fun scan(text: String): List<Cue> {
        val hits = ArrayList<Cue>()
        val n = text.length
        var i = 0
        while (i < n) {
            var node = trie
            var j = i
            var lastLen = 0
            var lastCue: Cue? = null
            while (j < n) {
                val next = node.children[text[j]] ?: break
                node = next
                j++
                val c = node.cue
                if (c != null) {
                    lastLen = j - i
                    lastCue = c
                }
            }
            if (lastCue != null) {
                hits.add(lastCue)
                i += lastLen
            } else {
                i++
            }
        }
        return hits
    }

    // Priority order: loud emotions win ties.
    private val priorityOrder = listOf(Emotion.ANGRY, Emotion.EXCITED, Emotion.HAPPY, Emotion.SAD, Emotion.GENTLE)

    /** Returns the dominant [Emotion] for [text], without style multipliers. */
    fun classify(text: String): Emotion {
        val low = text.lowercase()
        val counts = IntArray(Emotion.entries.size)
        for (hit in scan(low)) {
            counts[hit.emotion.ordinal] += hit.score
        }

        var best = Emotion.NEUTRAL
        var bestScore = 0
        for (e in priorityOrder) {
            val s = counts[e.ordinal]
            if (s > bestScore) { best = e; bestScore = s }
        }
        return best
    }

    /** Shorthand used by tests and the builder. */
    fun analyze(text: String, isDialogue: Boolean, isQuestion: Boolean, deliveryTag: String = ""): EmotionStyle {
        // An explicit delivery direction takes precedence: “太好了” can be whispered or bitter.
        val directed = if (isDialogue && deliveryTag.isNotEmpty()) emotionFromTag(deliveryTag) else null
        val expressive = directed ?: STYLES.getValue(classify(text))
        // Keep narration steady while allowing a hint of the scene's tone through.
        val base = if (isDialogue) expressive else expressive.copy(
            pitch = 1f + (expressive.pitch - 1f) * 0.3f,
            rate = 1f + (expressive.rate - 1f) * 0.3f,
            volume = 1f + (expressive.volume - 1f) * 0.3f,
        )
        val paused = base.copy(pauseAfterMs = pauseFor(base, text))
        return withQuestionBump(paused, isQuestion)
    }

    /** Bump pitch slightly for questions, whatever the base emotion. */
    fun withQuestionBump(style: EmotionStyle, isQuestion: Boolean): EmotionStyle =
        if (isQuestion) style.copy(pitch = style.pitch * 1.06f) else style

    /** Let the engine breathe on punctuation. Keep the narrator level, and
     * avoid making a shout sound like a different, higher-pitched actor. */
    fun perform(style: EmotionStyle, dialogue: Boolean, text: String): EmotionStyle {
        val ending = text.trimEnd().lastOrNull()
        if (!dialogue) return NEUTRAL.copy(pauseAfterMs = when (ending) {
            '：', ':', '，', ',' -> 55
            '…' -> 300
            else -> 170
        })
        val pause = when (ending) {
            '…' -> 320
            '—' -> 200
            '，', ',' -> 45
            else -> when (style.emotion) {
                Emotion.ANGRY, Emotion.EXCITED -> 85
                Emotion.GENTLE -> 165
                Emotion.SAD -> 260
                else -> 115
            }
        }
        return style.copy(
            pitch = 1f + (style.pitch - 1f) * 0.65f,
            rate = style.rate.coerceIn(0.86f, 1.13f),
            volume = if (style.emotion == Emotion.GENTLE) 0.75f else style.volume.coerceAtMost(1f),
            pauseAfterMs = pause,
        )
    }

    /**
     * Total silence to insert after speaking [text] in [style]: the
     * emotion's base pause (calm anger snaps into the next line at ~40ms,
     * sadness trails off for ~320ms) plus a bit more when the sentence ends
     * on terminal punctuation (。！？ add ~80ms; a trailing ，ends mid-breath
     * so it adds nothing extra).
     */
    fun pauseFor(style: EmotionStyle, text: String): Int {
        val bonus = when (text.trimEnd().lastOrNull()) {
            '。', '！', '？', '.', '!', '?' -> 80
            '…' -> 250
            else -> 0
        }
        return style.pauseAfterMs + bonus
    }

    /**
     * Emotion carried by a narration tag like `笑道` / `怒道` / `低声说`.
     * Used when the quoted words themselves are emotionally neutral but the
     * attribution line tells us how they were said. Reuses [classify] (and
     * therefore the same weighting / false-friend handling) on the tail of
     * the tag so a tag like `他客气地说` doesn't misfire as anger either.
     */
    fun emotionFromTag(tagText: String): EmotionStyle? {
        val tail = tagText.takeLast(16)
        val emotion = when (tail) {
            "whispered", "murmured", "小声说", "小声说道", "小声道", "小声问", "小声问道" -> Emotion.GENTLE
            "惊呼道", "惊讶道" -> Emotion.EXCITED
            "shouted", "exclaimed" -> Emotion.EXCITED
            "cried" -> Emotion.SAD
            else -> classify(tail)
        }
        return if (emotion == Emotion.NEUTRAL) null else STYLES.getValue(emotion)
    }

    /** Emotion -> pitch / rate / volume multipliers and base pause. */
    private val STYLES = mapOf(
        Emotion.NEUTRAL to EmotionStyle(Emotion.NEUTRAL, 1.00f, 1.00f, 1.00f, pauseAfterMs = 120),
        Emotion.HAPPY to EmotionStyle(Emotion.HAPPY, 1.22f, 1.05f, 1.00f, pauseAfterMs = 120),
        Emotion.SAD to EmotionStyle(Emotion.SAD, 0.86f, 0.80f, 0.90f, pauseAfterMs = 320),
        Emotion.ANGRY to EmotionStyle(Emotion.ANGRY, 1.18f, 1.18f, 1.15f, pauseAfterMs = 40),
        Emotion.EXCITED to EmotionStyle(Emotion.EXCITED, 1.30f, 1.24f, 1.08f, pauseAfterMs = 60),
        Emotion.GENTLE to EmotionStyle(Emotion.GENTLE, 0.92f, 0.86f, 0.86f, pauseAfterMs = 220),
    )
}
