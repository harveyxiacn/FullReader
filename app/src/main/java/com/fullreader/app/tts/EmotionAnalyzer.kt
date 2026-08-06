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
 */
object EmotionAnalyzer {

    /** The neutral reference style (multipliers are all 1.0). */
    val NEUTRAL: EmotionStyle = EmotionStyle(Emotion.NEUTRAL, 1.0f, 1.0f, 1.0f)

    private val angryWords = listOf(
        "火冒三丈", "暴跳如雷", "怒不可遏", "气急败坏", "咬牙切齿", "大发雷霆", "怒火中烧",
        "勃然大怒", "雷霆大怒", "愤然", "怒吼", "破口大骂", "怒气冲冲", "怒发冲冠",
        "愤怒", "生气", "大怒", "气", "骂", "吼", "嚷", "咬牙", "怒", "愤", "暴跳",
        "恼", "斥", "怒斥", "恨恨", "冷冷", "厉声", "大怒道", "沉声道",
    )

    private val sadWords = listOf(
        "泪流满面", "嚎啕大哭", "泣不成声", "悲从中来", "肝肠寸断", "心如刀绞", "痛不欲生",
        "潸然泪下", "泪如雨下", "声泪俱下", "伤心欲绝", "黯然神伤", "泣不成声", "黯然",
        "哽咽", "抽泣", "呜咽", "悲伤", "难过", "伤心", "心碎", "凄", "哀", "叹",
        "悲", "泣", "哭", "泪", "呜咽", "黯然", "伤心欲绝",
    )

    private val happyWords = listOf(
        "眉开眼笑", "喜笑颜开", "心花怒放", "兴高采烈", "乐不可支", "开怀大笑", "喜上眉梢",
        "笑逐颜开", "欣喜若狂", "眉飞色舞", "喜出望外", "哈哈大笑", "笑容满面",
        "笑", "高兴", "开心", "欢喜", "欢快", "愉悦", "乐", "喜", "微笑", "笑着",
        "咯咯", "哈哈哈", "嘻嘻", "哈哈", "有意思", "太好了", "太棒", "真棒", "不错", "棒极了", "好极了",
    )

    private val excitedWords = listOf(
        "欢呼雀跃", "一蹦三尺", "欣喜若狂", "激动不已", "热血沸腾", "欣喜万分",
        "喊", "叫", "惊", "大声", "惊呼", "激动", "兴奋", "蹦", "跳起来", "尖叫",
        "大喊", "高声", "急忙", "迫不及待", "跳了起来",
    )

    private val gentleWords = listOf(
        "轻声", "低声", "温柔", "柔和", "细语", "呢喃", "悄声", "耳语", "悄悄",
        "柔声", "温声", "低低", "轻声细语", "柔声道", "轻声道", "低语",
    )

    /** Shorthand used by tests and the builder. */
    fun analyze(text: String, isDialogue: Boolean, isQuestion: Boolean): EmotionStyle =
        withQuestionBump(STYLES.getValue(classify(text)), isQuestion)

    /** Bump pitch slightly for questions, whatever the base emotion. */
    fun withQuestionBump(style: EmotionStyle, isQuestion: Boolean): EmotionStyle =
        if (isQuestion) style.copy(pitch = style.pitch * 1.06f) else style

    /**
     * Emotion carried by a narration tag like `笑道` / `怒道` / `低声说`.
     * Used when the quoted words themselves are emotionally neutral but the
     * attribution line tells us how they were said.
     */
    fun emotionFromTag(tagText: String): EmotionStyle? {
        val tail = tagText.takeLast(16)
        return when {
            tail.containsAny("怒道", "怒斥", "勃然大怒", "破口大骂", "厉声", "沉声", "骂", "吼", "嚷", "怒", "气", "斥") ->
                STYLES.getValue(Emotion.ANGRY)
            tail.containsAny("哭道", "哽咽", "抽泣", "呜咽", "泪", "哭", "泣", "哀", "叹") ->
                STYLES.getValue(Emotion.SAD)
            tail.containsAny("笑道", "笑着说", "笑着", "笑说", "微笑", "笑", "高兴", "开心", "乐") ->
                STYLES.getValue(Emotion.HAPPY)
            tail.containsAny("轻声", "低声", "悄悄", "柔声", "温声", "呢喃", "耳语", "细语", "低低", "喃喃") ->
                STYLES.getValue(Emotion.GENTLE)
            tail.containsAny("喊", "叫道", "大声", "激动", "兴奋", "急忙", "跳", "惊呼", "尖叫", "喊叫") ->
                STYLES.getValue(Emotion.EXCITED)
            else -> null
        }
    }

    private fun String.containsAny(vararg words: String): Boolean =
        words.any { contains(it) }

    /** Returns the dominant [Emotion] for [text], without style multipliers. */
    fun classify(text: String): Emotion {
        val low = text.lowercase()
        val counts = IntArray(Emotion.entries.size)
        counts[Emotion.ANGRY.ordinal] = countHits(low, angryWords)
        counts[Emotion.EXCITED.ordinal] = countHits(low, excitedWords)
        counts[Emotion.HAPPY.ordinal] = countHits(low, happyWords)
        counts[Emotion.SAD.ordinal] = countHits(low, sadWords)
        counts[Emotion.GENTLE.ordinal] = countHits(low, gentleWords)

        var best = Emotion.NEUTRAL
        var bestCount = 0
        // Priority order: loud emotions win ties.
        for (e in listOf(Emotion.ANGRY, Emotion.EXCITED, Emotion.HAPPY, Emotion.SAD, Emotion.GENTLE)) {
            val c = counts[e.ordinal]
            if (c > bestCount) { best = e; bestCount = c }
        }
        return best
    }

    /** Emotion -> pitch / rate / volume multipliers. */
    private val STYLES = mapOf(
        Emotion.NEUTRAL to EmotionStyle(Emotion.NEUTRAL, 1.00f, 1.00f, 1.00f),
        Emotion.HAPPY to EmotionStyle(Emotion.HAPPY, 1.22f, 1.05f, 1.00f),
        Emotion.SAD to EmotionStyle(Emotion.SAD, 0.86f, 0.80f, 0.90f),
        Emotion.ANGRY to EmotionStyle(Emotion.ANGRY, 1.18f, 1.18f, 1.15f),
        Emotion.EXCITED to EmotionStyle(Emotion.EXCITED, 1.30f, 1.24f, 1.08f),
        Emotion.GENTLE to EmotionStyle(Emotion.GENTLE, 0.92f, 0.86f, 0.86f),
    )

    private fun countHits(low: String, words: List<String>): Int {
        var n = 0
        for (w in words) {
            var from = 0
            while (true) {
                val i = low.indexOf(w, from)
                if (i < 0) break
                n++
                from = i + w.length
            }
        }
        return n
    }
}
