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
 * How an utterance should be spoken. All fields are multipliers applied on top
 * of the engine defaults (1.0 = unchanged); [volume] is 0..1 for Android TTS.
 */
data class EmotionStyle(
    val emotion: Emotion,
    val pitch: Float,
    val rate: Float,
    val volume: Float,
)

/** One speakable unit of text, tagged with its role voice and emotion. */
data class Utterance(
    val index: Int,
    /** Role key from [RoleTracker], or [RoleTracker.NARRATOR] for narration. */
    val role: String,
    val isDialogue: Boolean,
    val text: String,
    /** Absolute char offsets into the full book text. */
    val start: Int,
    val end: Int,
    val emotion: EmotionStyle,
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
}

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
)
