package com.fullreader.app.tts

/**
 * Turns a slice of book text into a list of speakable [Utterance]s.
 *
 * Pipeline per paragraph: extract about [MAX_PARA] chars (bounded by a newline)
 * → [DialogueSplitter] into narration/dialogue segments → [RoleTracker]
 * assigns role voices to recurring speakers (fed the surrounding narration
 * so it can also infer gender) → [SentenceSplitter] into sentences →
 * [EmotionAnalyzer] picks pitch/rate/volume for each → [TextNormalizer]
 * turns the sentence into what actually gets spoken.
 *
 * [Utterance.text] is always the untouched book text (the reader highlights
 * exactly this span while it plays); [Utterance.spokenText] is the — possibly
 * very different-looking — string handed to the TTS engine. Keeping the two
 * separate is what lets [TextNormalizer] rewrite numbers/symbols/polyphones
 * freely without ever touching what's on screen.
 */
object AloudBuilder {

    private const val MAX_PARA = 600
    private const val MAX_QUOTED_PARA = 1800

    private data class Part(val segment: DialogueSplitter.Segment, val speaker: String?, val role: String)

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
     * @param normalize  run [TextNormalizer] over each sentence to produce
     *                   [Utterance.spokenText]; when false, spokenText is the
     *                   raw sentence text.
     * @param rolePlay   assign recurring speakers their own [RoleTracker]
     *                   role voice; when false every utterance — dialogue or
     *                   narration — speaks on [RoleTracker.NARRATOR] instead
     *                   (the "分角色朗读" toggle).
     */
    fun buildParagraph(
        text: String,
        from: Int,
        tracker: RoleTracker,
        baseIndex: Int,
        normalize: Boolean = true,
        rolePlay: Boolean = true,
        dramaMode: Boolean = false,
        distinctVoiceRoles: Set<String> = emptySet(),
        chapterIndex: Int = 0,
        chapterStart: Int = 0,
        chapterEnd: Int = text.length,
    ): ParagraphResult {
        val n = minOf(chapterEnd, text.length)
        if (from >= n) return ParagraphResult(emptyList(), from, from)

        // A saved position usually points *inside* the quotes. Read the context
        // for casting, but never enqueue earlier text or count completed turns.
        var contextStart = from
        while (contextStart > chapterStart && from - contextStart < MAX_QUOTED_PARA && text[contextStart - 1] != '\n') {
            contextStart--
        }
        val end = DialogueSplitter.chunkEnd(
            text, contextStart, minOf(n, from + MAX_PARA), minOf(n, from + MAX_QUOTED_PARA),
        )
        val nextStart = if (end < n && text[end] == '\n') end + 1 else end

        val paraText = text.substring(contextStart, end)
        val utterances = ArrayList<Utterance>()
        var idx = baseIndex
        var lastNarration = ""

        val segments = DialogueSplitter.split(paraText)
        if (segments.none { it.isDialogue } || !rolePlay) tracker.endExchange()
        val parts = ArrayList<Part>(segments.size)
        val omissions = linkedSetOf<IntRange>()
        for (seg in segments) {
            if (!seg.isDialogue) lastNarration = seg.text
            if (contextStart + seg.start + seg.text.length <= from) continue
            val turn = if (seg.isDialogue && rolePlay) {
                tracker.resolveTurn(text, contextStart + seg.start, seg, segments.size == 1, lastNarration)
            } else null
            val speaker = turn?.speaker
            val role = turn?.role ?: RoleTracker.NARRATOR
            if (seg.cueRange != null && role in distinctVoiceRoles && role != RoleTracker.NARRATOR) {
                val repeat = tracker.isRepeatCue(role, chapterIndex, contextStart + seg.cueRange.first)
                if (dramaMode && repeat && (!normalize || TextNormalizer.normalize(seg.text).isNotBlank())) {
                    omissions.add(seg.cueRange)
                }
            }
            parts.add(Part(seg, speaker, role))
        }
        for ((seg, speaker, role) in parts) {
            val slices = if (seg.isDialogue || omissions.isEmpty()) listOf(seg)
                else narrationWithoutCues(seg, omissions)
            for (slice in slices) {
                val skip = (from - contextStart - slice.start).coerceAtLeast(0)
                if (skip >= slice.text.length) continue
                for (sent in SentenceSplitter.split(slice.text.substring(skip))) {
                    val absStart = contextStart + slice.start + skip + sent.start
                    val emotion = EmotionAnalyzer.analyze(
                        sent.text, seg.isDialogue, isQuestion(sent.text), seg.deliveryTag,
                    )
                    val spokenText = if (normalize) TextNormalizer.normalize(sent.text) else sent.text
                    if (spokenText.isBlank()) continue
                    utterances.add(Utterance(
                        index = idx++,
                        role = role,
                        isDialogue = seg.isDialogue,
                        text = sent.text,
                        start = absStart,
                        end = absStart + sent.text.length,
                        emotion = if (dramaMode) EmotionAnalyzer.perform(emotion, seg.isDialogue, sent.text) else emotion,
                        speaker = speaker,
                        inferredSpeaker = seg.speaker == null && speaker != null,
                        spokenText = spokenText,
                    ))
                }
            }
        }
        return ParagraphResult(utterances, from, nextStart)
    }

    /** Slice around exact source ranges. Never rewrite prose or shift its offsets. */
    private fun narrationWithoutCues(
        segment: DialogueSplitter.Segment,
        omissions: Set<IntRange>,
    ): List<DialogueSplitter.Segment> = buildList {
        var pos = segment.start
        val end = segment.start + segment.text.length
        fun appendUntil(stop: Int) {
            if (stop > pos) add(segment.copy(start = pos, text = segment.text.substring(pos - segment.start, stop - segment.start)))
        }
        for (cue in omissions) {
            if (cue.first < pos || cue.last >= end) continue
            appendUntil(cue.first)
            pos = cue.last + 1
        }
        appendUntil(end)
    }

    private fun isQuestion(text: String): Boolean {
        val t = text.trimEnd()
        return t.endsWith('？') || t.endsWith('?') || t.endsWith('吗')
    }
}
