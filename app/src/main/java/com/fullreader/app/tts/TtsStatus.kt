package com.fullreader.app.tts

import android.content.Context
import android.content.Intent
import android.os.Bundle
import com.fullreader.app.tts.studio.TrackPosition
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Live status of the reading-aloud foreground service. The UI observes
 * [TtsStatusHolder.state] to show the mini player, the karaoke highlight and
 * the TTS panel.
 */
data class TtsStatus(
    val isPlaying: Boolean = false,
    val isPaused: Boolean = false,
    val isFinished: Boolean = false,
    val bookId: String? = null,
    val title: String = "",
    val currentText: String = "",
    val chapterIndex: Int = 0,
    val chapterCount: Int = 0,
    /** Absolute char offset of the start of the sentence being spoken. */
    val offset: Long = 0L,
    /** Absolute char offset just past the sentence being spoken. */
    val offsetEnd: Long = 0L,
    val positionInBook: Float = 0f,
    /** Detected character name for the current line, blank for narration. */
    val speaker: String = "",
    /** Display name of the current emotion, e.g. 愤怒. */
    val emotion: String = "",
    /** Characters that earned a role voice so far, for the panel. */
    val roles: List<RoleBadge> = emptyList(),
    /** Seconds left on the sleep timer; -1 when no timer is armed. */
    val sleepRemainingSec: Int = -1,
    /** True when the timer is set to "finish the current chapter". */
    val sleepAtChapterEnd: Boolean = false,
    val sleepPresetMinutes: Int = -1,
    /** A one-shot handoff to the reader after stopping at a chapter boundary. */
    val chapterStopped: Boolean = false,
    val error: String? = null,
    val preparing: Boolean = false,
    val narratorVoice: String? = null,
    val roleVoices: Map<String, String> = emptyMap(),
    val track: TrackPosition? = null,
    val trackUnavailable: Boolean = false,
    val systemSpeechError: Boolean = false,
) {
    /** A local recording doesn't require a system voice. Preserve book and
     * damaged-track errors, and leave the service's retry state untouched. */
    fun forPlaybackSource(
        recorded: Boolean,
        visibleChapter: Int = chapterIndex,
        autoFollow: Boolean = true,
    ): TtsStatus {
        if (error == null) return this
        val differentChapter = chapterCount > 0 && visibleChapter != chapterIndex
        // Keep the failure visible until the reader receives the new cursor.
        // Once followed, it must not travel with the user to other chapters.
        if (differentChapter && (chapterStopped || !autoFollow)) return this
        return if (differentChapter || (recorded && !trackUnavailable && systemSpeechError)) {
            copy(error = null, systemSpeechError = false)
        } else this
    }

    /** Offer a detour only on an actual speech failure. Never skip text
     * automatically and never present the failed chapter as its own remedy. */
    fun nextRecordedChapter(recorded: Set<Int>): Int? {
        if (error == null || !systemSpeechError || chapterIndex in recorded) return null
        return recorded.filter { it > chapterIndex && it < chapterCount }.minOrNull()
    }
}

object TtsStatusHolder {
    private val _state = MutableStateFlow<TtsStatus?>(null)
    val state: StateFlow<TtsStatus?> = _state.asStateFlow()
    fun update(s: TtsStatus) { _state.value = s }
    fun clear() { _state.value = null }
    fun consumeChapterStop(stopped: TtsStatus) {
        // A sleep stop is fully consumed. An error remains actionable after
        // handing its position to the reader, without repeatedly moving it.
        if (stopped.chapterStopped) {
            val retained = if (stopped.error != null) stopped.copy(chapterStopped = false) else null
            _state.compareAndSet(stopped, retained)
        }
    }
    fun consumeFinished(finished: TtsStatus) {
        if (finished.isFinished) _state.compareAndSet(finished, null)
    }
}

/** Intent contract between the reader UI and [TtsReadingService]. */
object TtsCommands {
    const val ACTION_START = "com.fullreader.app.tts.START"
    const val ACTION_PAUSE = "com.fullreader.app.tts.PAUSE"
    const val ACTION_RESUME = "com.fullreader.app.tts.RESUME"
    const val ACTION_TOGGLE = "com.fullreader.app.tts.TOGGLE"
    const val ACTION_STOP = "com.fullreader.app.tts.STOP"
    const val ACTION_SKIP_FORWARD = "com.fullreader.app.tts.SKIP_FORWARD"
    const val ACTION_SKIP_BACK = "com.fullreader.app.tts.SKIP_BACK"
    const val ACTION_NEXT_CHAPTER = "com.fullreader.app.tts.NEXT_CHAPTER"
    const val ACTION_PREV_CHAPTER = "com.fullreader.app.tts.PREV_CHAPTER"

    /** Apply new speed / pitch / voices without restarting playback. */
    const val ACTION_UPDATE_SETTINGS = "com.fullreader.app.tts.UPDATE_SETTINGS"

    /** Arm or cancel the sleep timer ([EXTRA_SLEEP_MINUTES]). */
    const val ACTION_SLEEP_TIMER = "com.fullreader.app.tts.SLEEP_TIMER"

    /** Jump to an absolute char offset ([EXTRA_START_OFFSET]). */
    const val ACTION_SEEK = "com.fullreader.app.tts.SEEK"
    const val ACTION_SEEK_TRACK = "com.fullreader.app.tts.SEEK_TRACK"
    const val EXTRA_TRACK_MS = "trackMs"
    const val EXTRA_START_PAUSED = "startPaused"
    const val EXTRA_PREFER_RECORDING = "preferRecording"
    internal const val EXTRA_CONTINUE_SESSION = "continueSession"

    const val EXTRA_BOOK_ID = "bookId"
    const val EXTRA_TITLE = "title"
    const val EXTRA_START_OFFSET = "startOffset"
    const val EXTRA_SPEED = "speed"
    const val EXTRA_PITCH = "pitch"
    const val EXTRA_EMOTION = "emotion"
    const val EXTRA_ROLEPLAY = "rolePlay"
    const val EXTRA_DRAMA_MODE = "dramaMode"
    const val EXTRA_MAX_ROLES = "maxRoles"
    const val EXTRA_NARRATOR_VOICE = "narratorVoice"
    const val EXTRA_ROLE_VOICES = "roleVoices"
    const val EXTRA_AUTO_GENDER = "autoGender"
    const val EXTRA_NORMALIZE = "normalize"
    const val EXTRA_ANNOUNCE_CHAPTER = "announceChapter"
    const val EXTRA_PROSODY_PAUSE = "prosodyPause"

    /** Minutes until sleep; -1 cancels, 0 means "stop at end of chapter". */
    const val EXTRA_SLEEP_MINUTES = "sleepMinutes"

    fun serviceIntent(context: Context, action: String): Intent =
        Intent(context, TtsReadingService::class.java).apply {
            this.action = action
        }

    fun sleepTimerIntent(context: Context, minutes: Int): Intent =
        serviceIntent(context, ACTION_SLEEP_TIMER).apply {
            putExtra(EXTRA_SLEEP_MINUTES, minutes)
        }

    fun seekIntent(context: Context, offset: Long): Intent =
        serviceIntent(context, ACTION_SEEK).apply {
            putExtra(EXTRA_START_OFFSET, offset)
        }

    /** Push the current [TtsSettings] into a running service. */
    fun updateIntent(context: Context, settings: TtsSettings): Intent =
        serviceIntent(context, ACTION_UPDATE_SETTINGS).apply { putSettings(settings) }

    fun startIntent(
        context: Context,
        bookId: String,
        title: String,
        startOffset: Long,
        settings: TtsSettings,
    ): Intent = serviceIntent(context, ACTION_START).apply {
        putExtra(EXTRA_BOOK_ID, bookId)
        putExtra(EXTRA_TITLE, title)
        putExtra(EXTRA_START_OFFSET, startOffset)
        putSettings(settings)
    }

    private fun Intent.putSettings(s: TtsSettings) {
        putExtra(EXTRA_SPEED, s.speed)
        putExtra(EXTRA_PITCH, s.pitchBias)
        // Drama enables acting for this book without altering verbatim preferences.
        putExtra(EXTRA_EMOTION, s.dramaMode || s.emotionEnabled)
        putExtra(EXTRA_ROLEPLAY, s.dramaMode || s.rolePlayEnabled)
        putExtra(EXTRA_DRAMA_MODE, s.dramaMode)
        putExtra(EXTRA_PREFER_RECORDING, s.preferRecording)
        putExtra(EXTRA_MAX_ROLES, s.maxRoles)
        putExtra(EXTRA_NARRATOR_VOICE, s.narratorVoiceId)
        putExtra(EXTRA_ROLE_VOICES, Bundle().apply {
            s.roleVoiceIds.forEach { (role, voice) -> putString(role, voice) }
        })
        putExtra(EXTRA_AUTO_GENDER, s.autoGenderVoice)
        putExtra(EXTRA_NORMALIZE, s.normalizeText)
        putExtra(EXTRA_ANNOUNCE_CHAPTER, s.announceChapter)
        putExtra(EXTRA_PROSODY_PAUSE, s.prosodyPause)
    }

    /** Read a [TtsSettings] back out of an intent, falling back to defaults. */
    fun settingsFrom(intent: Intent, fallback: TtsSettings = TtsSettings()): TtsSettings {
        val roles = intent.getBundleExtra(EXTRA_ROLE_VOICES)?.let { bundle ->
            buildMap { bundle.keySet().forEach { role -> bundle.getString(role)?.let { put(role, it) } } }
        } ?: fallback.roleVoiceIds
        return fallback.copy(
            speed = intent.getFloatExtra(EXTRA_SPEED, fallback.speed),
            pitchBias = intent.getFloatExtra(EXTRA_PITCH, fallback.pitchBias),
            emotionEnabled = intent.getBooleanExtra(EXTRA_EMOTION, fallback.emotionEnabled),
            rolePlayEnabled = intent.getBooleanExtra(EXTRA_ROLEPLAY, fallback.rolePlayEnabled),
            dramaMode = intent.getBooleanExtra(EXTRA_DRAMA_MODE, fallback.dramaMode),
            preferRecording = intent.getBooleanExtra(EXTRA_PREFER_RECORDING, fallback.preferRecording),
            maxRoles = intent.getIntExtra(EXTRA_MAX_ROLES, fallback.maxRoles),
            narratorVoiceId = if (intent.hasExtra(EXTRA_NARRATOR_VOICE)) {
                intent.getStringExtra(EXTRA_NARRATOR_VOICE)
            } else fallback.narratorVoiceId,
            roleVoiceIds = roles,
            autoGenderVoice = intent.getBooleanExtra(EXTRA_AUTO_GENDER, fallback.autoGenderVoice),
            normalizeText = intent.getBooleanExtra(EXTRA_NORMALIZE, fallback.normalizeText),
            announceChapter = intent.getBooleanExtra(EXTRA_ANNOUNCE_CHAPTER, fallback.announceChapter),
            prosodyPause = intent.getBooleanExtra(EXTRA_PROSODY_PAUSE, fallback.prosodyPause),
        )
    }
}
