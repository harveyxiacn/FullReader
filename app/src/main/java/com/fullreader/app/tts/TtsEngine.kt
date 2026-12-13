package com.fullreader.app.tts

import android.content.Context
import android.media.AudioAttributes
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import java.util.Locale

/**
 * Thin wrapper around the Android [TextToSpeech] engine: voice discovery
 * (Mandarin / Cantonese / English…), per-utterance emotion modulation
 * (pitch / rate / volume), multi-role voice switching and role-voice
 * auto-assignment.
 *
 * All callbacks arrive on the main thread (the TTS engine's handler). The
 * caller ([TtsReadingService]) pipelines several utterances ahead with
 * `QUEUE_ADD` and relies on [onUtteranceStart] (not [onUtteranceDone]) to
 * know when a given utterance actually becomes audible — see the caveat on
 * [speak]: pitch/rate/voice are engine-global state latched at the moment
 * `speak()` is called, so the caller must set them fresh for every queued
 * utterance rather than once per batch. This class does that internally.
 */
class TtsEngine(private val context: Context) {

    private var tts: TextToSpeech? = null
    private var voiceMap = HashMap<String, Voice>()
    private var initialVoice: Voice? = null
    private var initialLocale: Locale? = null

    val defaultVoiceId: String?
        get() = initialVoice?.name ?: initialLocale?.let { "locale:${it.toLanguageTag()}" }

    @Volatile
    var ready: Boolean = false
        private set

    var baseSpeed: Float = 1.0f
    var pitchBias: Float = 1.0f
    var narratorVoiceId: String? = null
    var roleVoiceIds: Map<String, String> = emptyMap()

    var onReady: ((Boolean) -> Unit)? = null

    /** Fires when an utterance actually starts being spoken (queue reached it). */
    var onUtteranceStart: ((String) -> Unit)? = null
    var onUtteranceDone: ((String) -> Unit)? = null
    var onUtteranceError: ((String) -> Unit)? = null

    /** Initialize the engine; [onReady] fires when done (main thread). */
    fun init() {
        val engine = TextToSpeech(context.applicationContext) { status ->
            ready = status == TextToSpeech.SUCCESS
            val t = tts
            if (ready && t != null) {
                initialVoice = t.voice ?: t.defaultVoice
                initialLocale = initialVoice?.locale ?: Locale.getDefault()
                t.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        utteranceId?.let { onUtteranceStart?.invoke(it) }
                    }
                    override fun onDone(utteranceId: String?) {
                        utteranceId?.let { onUtteranceDone?.invoke(it) }
                    }
                    override fun onStop(utteranceId: String?, interrupted: Boolean) {
                        // A flushed/interrupted item never reaches onDone — treat it
                        // as terminal so the caller's pipeline bookkeeping still frees
                        // up the slot instead of waiting forever.
                        utteranceId?.let { onUtteranceDone?.invoke(it) }
                    }
                    override fun onError(utteranceId: String?, errorCode: Int) {
                        Log.w("TtsEngine", "utterance error $errorCode ($utteranceId)")
                        utteranceId?.let { onUtteranceError?.invoke(it) }
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        utteranceId?.let { onUtteranceError?.invoke(it) }
                    }
                })
                rebuildVoiceMap()
            }
            onReady?.invoke(ready)
        }
        tts = engine
    }

    private fun rebuildVoiceMap() {
        val t = tts ?: return
        voiceMap.clear()
        t.voices?.forEach { v -> voiceMap[v.name] = v }
    }

    /**
     * All usable voices, zh-* and en-* only, ranked by locale (zh-CN first)
     * then by quality. Every distinct engine voice id is kept — a device
     * with six Mandarin voices offers all six, not one-per-gender, because
     * the multi-role feature needs a deep pool to assign a different voice
     * to each character.
     */
    fun listVoices(): List<TtsVoice> {
        val t = tts ?: return emptyList()
        val listed = t.voices.orEmpty()
        val raw = listed.filterNot { TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED in it.features.orEmpty() }
            .mapNotNull(::voiceToTtsVoice)
        if (listed.isEmpty()) {
            // Engine didn't expose a voice list — offer locale-based defaults.
            return fallbackLocales().filter { t.isLanguageAvailable(it) >= TextToSpeech.LANG_AVAILABLE }.map { loc ->
                TtsVoice(
                    id = "locale:${loc.toLanguageTag()}",
                    name = displayName(loc),
                    locale = loc.toLanguageTag(),
                    gender = "",
                    quality = "normal",
                    isNetwork = false,
                )
            }
        }
        val byId = LinkedHashMap<String, TtsVoice>()
        for (v in raw) {
            if (!VoiceCasting.supports(v.locale)) continue
            byId.putIfAbsent(v.id, v)
        }
        val localeRank = mapOf(
            "zh-CN" to 0, "zh-HK" to 1, "zh-TW" to 2, "zh-MO" to 3,
            "en-US" to 4, "en-GB" to 5,
        )
        val sorted = byId.values.sortedWith(
            compareBy<TtsVoice> { localeRank[it.locale] ?: 99 }
                .thenBy { it.isNetwork }
                .thenByDescending { qualityRank(it.quality) }
                .thenBy { it.id }
        )
        return VoiceCasting.labelVoices(sorted)
    }

    private fun voiceToTtsVoice(v: Voice): TtsVoice? = runCatching {
        TtsVoice(
            id = v.name,
            name = v.name.substringAfterLast('_'),
            locale = v.locale.toLanguageTag(),
            gender = when {
                "female" in v.features -> "female"
                "male" in v.features -> "male"
                else -> ""
            },
            quality = when (v.quality) {
                Voice.QUALITY_VERY_HIGH -> "very_high"
                Voice.QUALITY_HIGH -> "high"
                Voice.QUALITY_NORMAL -> "normal"
                else -> "low"
            },
            isNetwork = v.isNetworkConnectionRequired,
        )
    }.getOrNull()

    private fun resolveVoice(t: TextToSpeech, voiceId: String?) {
        fun select(id: String?): Boolean {
            if (id == null) return false
            if (id.startsWith("locale:")) {
                val locale = Locale.forLanguageTag(id.removePrefix("locale:"))
                return t.voice?.locale == locale || t.setLanguage(locale) >= TextToSpeech.LANG_AVAILABLE
            }
            val voice = voiceMap[id] ?: initialVoice?.takeIf { it.name == id } ?: return false
            return t.voice == voice || t.setVoice(voice) == TextToSpeech.SUCCESS
        }
        if (select(voiceId)) return
        if (narratorVoiceId != voiceId && select(narratorVoiceId)) return
        if (!select(defaultVoiceId)) initialLocale?.let { t.setLanguage(it) }
    }

    /**
     * Speak [text] with the voice mapped to [role], modulated by [emotion].
     * [utteranceId] is reported back via [onUtteranceStart]/[onUtteranceDone]/
     * [onUtteranceError]. Safe to call several times in a row with
     * `QUEUE_ADD` semantics to keep the engine's queue pipelined — pitch /
     * rate / voice are (re)applied right here, before every single call, so
     * queueing ahead never lets a stale setting leak into the next utterance.
     */
    fun speak(text: String, utteranceId: String, role: String, emotion: EmotionStyle) {
        val t = tts ?: return
        if (text.isBlank()) {
            onUtteranceDone?.invoke(utteranceId)
            return
        }
        val voiceId = if (role == RoleTracker.NARRATOR) narratorVoiceId else roleVoiceIds[role]
        resolveVoice(t, voiceId)
        t.setPitch(emotion.pitch * pitchBias)
        t.setSpeechRate(baseSpeed * emotion.rate)
        val params = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, emotion.volume.coerceIn(0f, 1f))
        }
        val result = t.speak(text, TextToSpeech.QUEUE_ADD, params, utteranceId)
        if (result == TextToSpeech.ERROR) {
            onUtteranceError?.invoke(utteranceId)
        }
    }

    /**
     * Queue [ms] of silence after the previous utterance (prosody pause).
     * Reported back the same way a spoken utterance is.
     */
    fun silence(ms: Int, utteranceId: String) {
        val t = tts ?: return
        if (ms <= 0) {
            onUtteranceDone?.invoke(utteranceId)
            return
        }
        val result = t.playSilentUtterance(ms.toLong(), TextToSpeech.QUEUE_ADD, utteranceId)
        if (result == TextToSpeech.ERROR) {
            onUtteranceError?.invoke(utteranceId)
        }
    }

    /**
     * Speak a short audition line with [voiceId] right away, flushing
     * whatever this engine instance was doing. The UI is expected to use a
     * dedicated short-lived [TtsEngine] for previews (see [MainViewModel]'s
     * voice discovery instance) so this never competes with a reading
     * session's own engine/queue.
     */
    fun preview(voiceId: String) {
        val t = tts ?: return
        resolveVoice(t, voiceId)
        val text = if (t.voice?.locale?.language == "en") "Listen. Can you hear the rain?" else "听，你听见雨声了吗？"
        t.setPitch(1.0f)
        t.setSpeechRate(1.0f)
        t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "preview")
    }

    /** Stop current + queued speech (used for pause / skip / stop). */
    fun stop() {
        tts?.stop()
    }

    fun shutdown() {
        runCatching { tts?.shutdown() }
        tts = null
        ready = false
        voiceMap.clear()
    }

    /** Pitch separation for up to six parts sharing the same installed voice. */
    fun pitchOffsetFor(roleKey: String): Float = when (roleKey) {
        "R0" -> -0.08f
        "R1" -> 0.08f
        "R2" -> -0.14f
        "R3" -> 0.14f
        "R4" -> -0.19f
        "R5" -> 0.19f
        else -> 0f
    }

    private fun fallbackLocales(): List<Locale> = listOf(
        Locale("zh", "CN"), Locale("zh", "HK"), Locale("zh", "TW"), Locale("zh", "MO"),
        Locale("en", "US"), Locale("en", "GB"),
    )

    private fun displayName(loc: Locale): String {
        val tag = loc.toLanguageTag()
        return when (tag) {
            "zh-CN" -> "普通话（中国大陆）"
            "zh-HK" -> "粤语（香港）"
            "zh-TW" -> "国语（台湾）"
            "zh-MO" -> "粤语（澳门）"
            "en-US" -> "English (US)"
            "en-GB" -> "English (UK)"
            else -> tag
        }
    }

    private fun qualityRank(q: String): Int = when (q) {
        "very_high" -> 3
        "high" -> 2
        "normal" -> 1
        else -> 0
    }
}
