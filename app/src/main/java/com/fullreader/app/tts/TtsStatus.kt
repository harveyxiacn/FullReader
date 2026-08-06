package com.fullreader.app.tts

import android.content.Context
import android.content.Intent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Live status of the reading-aloud foreground service. The UI observes
 * [TtsStatusHolder.state] to show the mini player / TTS panel.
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
    val offset: Long = 0L,
    val positionInBook: Float = 0f,
    val error: String? = null,
)

object TtsStatusHolder {
    private val _state = MutableStateFlow<TtsStatus?>(null)
    val state: StateFlow<TtsStatus?> = _state.asStateFlow()
    fun update(s: TtsStatus) { _state.value = s }
    fun clear() { _state.value = null }
}

/** Intent contract between the reader UI and [TtsReadingService]. */
object TtsCommands {
    const val ACTION_START = "com.fullreader.app.tts.START"
    const val ACTION_PAUSE = "com.fullreader.app.tts.PAUSE"
    const val ACTION_RESUME = "com.fullreader.app.tts.RESUME"
    const val ACTION_STOP = "com.fullreader.app.tts.STOP"
    const val ACTION_SKIP_FORWARD = "com.fullreader.app.tts.SKIP_FORWARD"
    const val ACTION_SKIP_BACK = "com.fullreader.app.tts.SKIP_BACK"

    const val EXTRA_BOOK_ID = "bookId"
    const val EXTRA_TITLE = "title"
    const val EXTRA_START_OFFSET = "startOffset"
    const val EXTRA_SPEED = "speed"
    const val EXTRA_PITCH = "pitch"
    const val EXTRA_EMOTION = "emotion"
    const val EXTRA_NARRATOR_VOICE = "narratorVoice"
    const val EXTRA_ROLE_VOICES = "roleVoices"

    fun serviceIntent(context: Context, action: String, startId: Int = 0): Intent =
        Intent(context, TtsReadingService::class.java).apply {
            this.action = action
        }

    fun startIntent(
        context: Context,
        bookId: String,
        title: String,
        startOffset: Long,
        speed: Float = 1.0f,
        pitch: Float = 1.0f,
        emotion: Boolean = true,
        narratorVoice: String? = null,
        roleVoices: Map<String, String> = emptyMap(),
    ): Intent = serviceIntent(context, ACTION_START).apply {
        putExtra(EXTRA_BOOK_ID, bookId)
        putExtra(EXTRA_TITLE, title)
        putExtra(EXTRA_START_OFFSET, startOffset)
        putExtra(EXTRA_SPEED, speed)
        putExtra(EXTRA_PITCH, pitch)
        putExtra(EXTRA_EMOTION, emotion)
        putExtra(EXTRA_NARRATOR_VOICE, narratorVoice)
        putExtra(EXTRA_ROLE_VOICES, HashMap(roleVoices))
    }
}
