package com.fullreader.app.tts

/**
 * Turns a slice of book text into a list of speakable [Utterance]s.
 *
 * Pipeline per paragraph: extract ≤ [MAX_PARA] chars (bounded by a newline)
 * → [DialogueSplitter] into narration/dialogue segments → [RoleTracker]
 * assigns role voices to recurring speakers → [SentenceSplitter] into
 * sentences → [EmotionAnalyzer] picks pitch/rate/volume for each.
 */
object AloudBuilder {

    private const val MAX_PARA = 600

    data class ParagraphResult(
        val utterances: List<Utterance>,
        /** Absolute char offset where this paragraph began. */
        val startOffset: Int,
        /** Absolute char offset just past the paragraph (start of next read). */
        val endOffset: Int,
    )

    /**
     * @param from       absolute offset into [text] to start reading
     * @param baseIndex  utterance sequence base (each produced utterance gets
     *                   baseIndex + position, so the caller can track a global
     *                   monotonically-increasing id across paragraphs)
     */
    fun buildParagraph(text: String, from: Int, tracker: RoleTracker, baseIndex: Int): ParagraphResult {
        val n = text.length
        if (from >= n) return ParagraphResult(emptyList(), from, from)

        var end = from
        while (end < n && end - from < MAX_PARA && text[end] != '\n') end++
        val nextStart = if (end < n && text[end] == '\n') end + 1 else end

        val paraText = text.substring(from, end)
        val utterances = ArrayList<Utterance>()
        var idx = baseIndex
        var lastNarration = ""

        for (seg in DialogueSplitter.split(paraText)) {
            val role = if (seg.isDialogue) {
                tracker.roleFor(seg.speaker, seg.text.length)
            } else {
                RoleTracker.NARRATOR
            }
            if (!seg.isDialogue) {
                lastNarration = seg.text
            }
            val isQuestion = isQuestion(seg.text)
            for (sent in SentenceSplitter.split(seg.text)) {
                val absStart = from + seg.start + sent.start
                // The quoted words may be neutral while the attribution tag
                // (笑道 / 怒道 / 低声说) carries the tone — use the tag then.
                var emotion = EmotionAnalyzer.analyze(sent.text, seg.isDialogue, isQuestion)
                if (seg.isDialogue && emotion.emotion == Emotion.NEUTRAL) {
                    val tagEmotion = EmotionAnalyzer.emotionFromTag(lastNarration)
                    if (tagEmotion != null) {
                        emotion = EmotionAnalyzer.withQuestionBump(tagEmotion, isQuestion)
                    }
                }
                utterances.add(
                    Utterance(
                        index = idx++,
                        role = role,
                        isDialogue = seg.isDialogue,
                        text = sent.text,
                        start = absStart,
                        end = absStart + sent.text.length,
                        emotion = emotion,
                    )
                )
            }
        }
        return ParagraphResult(utterances, from, nextStart)
    }

    private fun isQuestion(text: String): Boolean {
        val t = text.trimEnd()
        return t.endsWith('？') || t.endsWith('?') || t.endsWith('吗')
    }
}
