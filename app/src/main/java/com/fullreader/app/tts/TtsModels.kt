package com.fullreader.app.tts

/**
 * Text-to-speech domain model, shared by the pure-Kotlin analysis layer and
 * the Android [TextToSpeech] engine.
 */

/** Emotional category assigned to an utterance. */
enum class Emotion(val displayName: String) {
    NEUTRAL("平静"),
    HAPPY("愉悦"),
    SAD("悲伤"),
    ANGRY("愤怒"),
    EXCITED("兴奋"),
    GENTLE("温柔"),
}

/**
 * How an utterance should be spoken. [pitch] / [rate] / [volume] are
 * multipliers applied on top of the engine defaults (1.0 = unchanged);
 * [volume] is 0..1 for Android TTS. [pauseAfterMs] is extra silence inserted
 * after the utterance — prosody matters as much as pitch for sounding human
 * (a sad line trails off, an angry line snaps straight into the next).
 */
data class EmotionStyle(
    val emotion: Emotion,
    val pitch: Float,
    val rate: Float,
    val volume: Float,
    val pauseAfterMs: Int = 0,
)

/** Inferred gender of a speaking character, used to auto-pick a voice. */
enum class Gender { MALE, FEMALE, UNKNOWN }

/** One speakable unit of text, tagged with its role voice and emotion. */
data class Utterance(
    val index: Int,
    /** Role key from [RoleTracker], or [RoleTracker.NARRATOR] for narration. */
    val role: String,
    val isDialogue: Boolean,
    /**
     * Original book text for this unit. Invariant: for a paragraph built by
     * [AloudBuilder], `bookText.substring(start, end) == text`, so the reader
     * can highlight exactly this range while it is being spoken.
     */
    val text: String,
    /** Absolute char offsets into the full book text. */
    val start: Int,
    val end: Int,
    val emotion: EmotionStyle,
    /** Detected character name, for the "who is speaking" UI. */
    val speaker: String? = null,
    /**
     * Text actually handed to the TTS engine — [text] after normalization
     * (numbers read as words, junk symbols dropped, polyphone fixes). Defaults
     * to [text] when normalization is off.
     */
    val spokenText: String = text,
    val inferredSpeaker: Boolean = false,
)

/** A voice offered by the device TTS engine (Mandarin / Cantonese / English…). */
data class TtsVoice(
    /** Engine voice id — used to select the voice via TextToSpeech. */
    val id: String,
    val name: String,
    val locale: String,     // e.g. "zh-CN", "zh-HK", "en-US"
    val gender: String,     // "male" / "female" / ""
    val quality: String,    // "very_high" / "high" / "normal" / "low"
    val isNetwork: Boolean,
) {
    val displayName: String
        get() = if (name.isNotBlank()) name else locale

    /** Human-readable label: 「普通话 · 女声 · 高品质」 */
    val displayLabel: String
        get() = buildString {
            append(localeLabel(locale))
            if (!id.startsWith("locale:") && name.isNotBlank()) append(" · ").append(name)
            when (gender) {
                "female" -> append(" · 女声")
                "male" -> append(" · 男声")
            }
            append(if (isNetwork) " · 联网" else " · 离线")
        }

    val genderEnum: Gender
        get() = when (gender) {
            "female" -> Gender.FEMALE
            "male" -> Gender.MALE
            else -> Gender.UNKNOWN
        }

    companion object {
        fun localeLabel(tag: String): String = when (tag) {
            "zh-CN", "cmn-CN", "zh-Hans-CN", "cmn-Hans-CN" -> "普通话"
            "zh-HK" -> "粤语（香港）"
            "zh-TW", "cmn-TW", "zh-Hant-TW" -> "国语（台湾）"
            "zh-MO" -> "粤语（澳门）"
            "en-US" -> "English (US)"
            "en-GB" -> "English (UK)"
            else -> if (tag.startsWith("yue")) "粤语" else tag
        }
    }
}

/** A character that earned a dedicated role voice, surfaced to the UI. */
data class RoleBadge(
    /** Role key, e.g. "R0". */
    val roleKey: String,
    /** Detected character name, e.g. 林晚. */
    val speaker: String,
    val gender: Gender = Gender.UNKNOWN,
    /** Number of spoken lines attributed to this character so far. */
    val lineCount: Int = 0,
)

/** User-adjustable TTS configuration (persisted by the UI layer). */
data class TtsSettings(
    val language: String = "zh-CN",
    val speed: Float = 1.0f,
    val pitchBias: Float = 1.0f,
    val emotionEnabled: Boolean = true,
    val rolePlayEnabled: Boolean = true,
    val maxRoles: Int = 4,
    /** Engine voice id used for narration (and any un-assigned speaker). */
    val narratorVoiceId: String? = null,
    /** Role key (e.g. "R0") -> engine voice id. */
    val roleVoiceIds: Map<String, String> = emptyMap(),
    /** Auto-assign a male/female voice from the character's inferred gender. */
    val autoGenderVoice: Boolean = true,
    /** Normalize numbers / junk symbols / polyphones before speaking. */
    val normalizeText: Boolean = true,
    /** Speak the chapter title when a new chapter starts. */
    val announceChapter: Boolean = true,
    /** Insert emotion-driven pauses between utterances. */
    val prosodyPause: Boolean = true,
    /** Let distinct actors deliver repeat dialogue without redundant speech tags. */
    val dramaMode: Boolean = false,
    /** Per-book preference, retained while listening to chapters without a track. */
    val preferRecording: Boolean = true,
) {
    val playRecording: Boolean get() = dramaMode && preferRecording
}
