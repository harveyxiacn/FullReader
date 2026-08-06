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
 * (pitch / rate / volume) and multi-role voice switching.
 *
 * All callbacks arrive on the main thread (the TTS engine's handler), so the
 * caller can drive a coroutine directly from [onUtteranceDone].
 */
class TtsEngine(private val context: Context) {

    private var tts: TextToSpeech? = null
    private var voiceMap = HashMap<String, Voice>()

    @Volatile
    var ready: Boolean = false
        private set

    var baseSpeed: Float = 1.0f
    var pitchBias: Float = 1.0f
    var emotionEnabled: Boolean = true
    var narratorVoiceId: String? = null
    var roleVoiceIds: Map<String, String> = emptyMap()

    var onReady: ((Boolean) -> Unit)? = null
    var onUtteranceDone: ((String) -> Unit)? = null
    var onUtteranceError: ((String) -> Unit)? = null

    /** Initialize the engine; [onReady] fires when done (main thread). */
    fun init() {
        val engine = TextToSpeech(context.applicationContext) { status ->
            ready = status == TextToSpeech.SUCCESS
            val t = tts
            if (ready && t != null) {
                t.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) {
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

    /** All usable voices, preferring zh-* then en-*, best quality per locale+gender. */
    fun listVoices(): List<TtsVoice> {
        val t = tts ?: return emptyList()
        val raw = t.voices?.mapNotNull { v -> voiceToTtsVoice(v) }.orEmpty()
        if (raw.isEmpty()) {
            // Engine didn't expose a voice list — offer locale-based defaults.
            return fallbackLocales().map { loc ->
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
        val byKey = HashMap<String, TtsVoice>()
        for (v in raw) {
            val key = "${v.locale}|${v.gender}"
            val prev = byKey[key]
            if (prev == null || qualityRank(v.quality) > qualityRank(prev.quality)) {
                byKey[key] = v
            }
        }
        val usable = byKey.values
            .filter { it.locale.startsWith("zh") || it.locale.startsWith("en") }
        val localeRank = mapOf(
            "zh-CN" to 0, "zh-HK" to 1, "zh-TW" to 2, "zh-MO" to 3,
            "en-US" to 4, "en-GB" to 5,
        )
        return usable.sortedBy { localeRank[it.locale] ?: 99 }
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

    /**
     * Speak [text] with the voice mapped to [role], modulated by [emotion].
     * [utteranceId] is reported back via [onUtteranceDone]/[onUtteranceError].
     */
    fun speak(text: String, utteranceId: String, role: String, emotion: EmotionStyle) {
        val t = tts ?: return
        if (text.isBlank()) {
            onUtteranceDone?.invoke(utteranceId)
            return
        }
        val voiceId = if (role == RoleTracker.NARRATOR) narratorVoiceId else roleVoiceIds[role]
        if (voiceId != null) {
            if (voiceId.startsWith("locale:")) {
                val loc = Locale.forLanguageTag(voiceId.removePrefix("locale:"))
                if (t.language != loc) t.language = loc
            } else {
                val v = voiceMap[voiceId]
                if (v != null && t.voice != v) t.voice = v
            }
        }
        val eff = if (emotionEnabled) emotion else EmotionAnalyzer.NEUTRAL
        t.setPitch(eff.pitch * pitchBias)
        t.setSpeechRate(baseSpeed * eff.rate)
        val params = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, eff.volume)
        }
        val result = t.speak(text, TextToSpeech.QUEUE_ADD, params, utteranceId)
        if (result == TextToSpeech.ERROR) {
            onUtteranceError?.invoke(utteranceId)
        }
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
