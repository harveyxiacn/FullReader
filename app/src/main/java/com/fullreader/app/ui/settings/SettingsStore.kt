package com.fullreader.app.ui.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.fullreader.app.tts.TtsSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/** Persistent user settings for the reader and the TTS engine. */
class SettingsStore(private val context: Context) {

    // ---- Reader ----
    private val KEY_FONT_SIZE = intPreferencesKey("reader_font_size")
    private val KEY_LINE_HEIGHT = floatPreferencesKey("reader_line_height")
    private val KEY_READER_THEME = stringPreferencesKey("reader_theme")

    data class ReaderSettings(
        val fontSize: Int = 18,
        val lineHeight: Float = 1.7f,
        val theme: String = "paper",   // paper | sepia | green | night
    )

    val readerSettings: Flow<ReaderSettings> = context.dataStore.data.map { p ->
        ReaderSettings(
            fontSize = p[KEY_FONT_SIZE] ?: 18,
            lineHeight = p[KEY_LINE_HEIGHT] ?: 1.7f,
            theme = p[KEY_READER_THEME] ?: "paper",
        )
    }

    suspend fun setReaderSettings(s: ReaderSettings) {
        context.dataStore.edit { p ->
            p[KEY_FONT_SIZE] = s.fontSize
            p[KEY_LINE_HEIGHT] = s.lineHeight
            p[KEY_READER_THEME] = s.theme
        }
    }

    // ---- TTS ----
    private val KEY_TTS_SPEED = floatPreferencesKey("tts_speed")
    private val KEY_TTS_PITCH = floatPreferencesKey("tts_pitch")
    private val KEY_TTS_EMOTION = booleanPreferencesKey("tts_emotion")
    private val KEY_TTS_ROLEPLAY = booleanPreferencesKey("tts_roleplay")
    private val KEY_TTS_MAX_ROLES = intPreferencesKey("tts_max_roles")
    private val KEY_TTS_NARRATOR_VOICE = stringPreferencesKey("tts_narrator_voice")
    private val KEY_TTS_ROLE_VOICES = stringSetPreferencesKey("tts_role_voices")

    val ttsSettings: Flow<TtsSettings> = context.dataStore.data.map { p ->
        val roleVoiceSet = p[KEY_TTS_ROLE_VOICES].orEmpty()
        val roleVoices = roleVoiceSet.mapNotNull { entry ->
            val i = entry.indexOf('|')
            if (i > 0) entry.substring(0, i) to entry.substring(i + 1) else null
        }.toMap()
        TtsSettings(
            speed = p[KEY_TTS_SPEED] ?: 1.0f,
            pitchBias = p[KEY_TTS_PITCH] ?: 1.0f,
            emotionEnabled = p[KEY_TTS_EMOTION] ?: true,
            rolePlayEnabled = p[KEY_TTS_ROLEPLAY] ?: true,
            maxRoles = p[KEY_TTS_MAX_ROLES] ?: 4,
            narratorVoiceId = p[KEY_TTS_NARRATOR_VOICE],
            roleVoiceIds = roleVoices,
        )
    }

    suspend fun setTtsSettings(s: TtsSettings) {
        context.dataStore.edit { p ->
            p[KEY_TTS_SPEED] = s.speed
            p[KEY_TTS_PITCH] = s.pitchBias
            p[KEY_TTS_EMOTION] = s.emotionEnabled
            p[KEY_TTS_ROLEPLAY] = s.rolePlayEnabled
            p[KEY_TTS_MAX_ROLES] = s.maxRoles
            if (s.narratorVoiceId == null) p.remove(KEY_TTS_NARRATOR_VOICE)
            else p[KEY_TTS_NARRATOR_VOICE] = s.narratorVoiceId
            p[KEY_TTS_ROLE_VOICES] = s.roleVoiceIds.map { (k, v) -> "$k|$v" }.toSet()
        }
    }
}
