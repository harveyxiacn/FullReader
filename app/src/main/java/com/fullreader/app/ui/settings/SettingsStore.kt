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
import kotlinx.coroutines.flow.first
import java.io.IOException

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/** Persistent user settings for the reader and the TTS engine. */
class SettingsStore(private val context: Context) {

    // ---- Reader ----
    private val KEY_FONT_SIZE = intPreferencesKey("reader_font_size")
    private val KEY_LINE_HEIGHT = floatPreferencesKey("reader_line_height")
    private val KEY_READER_THEME = stringPreferencesKey("reader_theme")
    private val KEY_FONT_FAMILY = stringPreferencesKey("reader_font_family")
    private val KEY_PAGE_MODE = stringPreferencesKey("reader_page_mode")
    private val KEY_MARGIN_H = intPreferencesKey("reader_margin_h")
    private val KEY_MARGIN_V = intPreferencesKey("reader_margin_v")
    private val KEY_PARA_SPACING = floatPreferencesKey("reader_para_spacing")
    private val KEY_FIRST_INDENT = booleanPreferencesKey("reader_first_indent")
    private val KEY_KEEP_SCREEN_ON = booleanPreferencesKey("reader_keep_screen_on")
    private val KEY_FULLSCREEN = booleanPreferencesKey("reader_fullscreen")
    private val KEY_BRIGHTNESS = floatPreferencesKey("reader_brightness")
    private val KEY_BOLD = booleanPreferencesKey("reader_bold")
    private val KEY_SHOW_FOOTER = booleanPreferencesKey("reader_show_footer")
    private val KEY_VOLUME_KEY_TURN = booleanPreferencesKey("reader_volume_key_turn")

    /**
     * @param pageMode  curl | cover | slide | none | scroll
     * @param fontFamily serif | sans | system
     * @param brightness -1 = follow system, else 0f..1f screen override
     * @param paragraphSpacing extra gap between paragraphs, in multiples of font size
     */
    data class ReaderSettings(
        val fontSize: Int = 18,
        val lineHeight: Float = 1.7f,
        val theme: String = "paper",
        val fontFamily: String = "serif",
        val pageMode: String = "curl",
        val marginH: Int = 20,
        val marginV: Int = 24,
        val paragraphSpacing: Float = 0.35f,
        val firstLineIndent: Boolean = true,
        val keepScreenOn: Boolean = true,
        val fullscreen: Boolean = true,
        val brightness: Float = -1f,
        val bold: Boolean = false,
        val showFooter: Boolean = true,
        val volumeKeyTurn: Boolean = true,
    )

    val readerSettings: Flow<ReaderSettings> = context.dataStore.data.map { p ->
        ReaderSettings(
            fontSize = p[KEY_FONT_SIZE] ?: 18,
            lineHeight = p[KEY_LINE_HEIGHT] ?: 1.7f,
            theme = p[KEY_READER_THEME] ?: "paper",
            fontFamily = p[KEY_FONT_FAMILY] ?: "serif",
            pageMode = p[KEY_PAGE_MODE] ?: "curl",
            marginH = p[KEY_MARGIN_H] ?: 20,
            marginV = p[KEY_MARGIN_V] ?: 24,
            paragraphSpacing = p[KEY_PARA_SPACING] ?: 0.35f,
            firstLineIndent = p[KEY_FIRST_INDENT] ?: true,
            keepScreenOn = p[KEY_KEEP_SCREEN_ON] ?: true,
            fullscreen = p[KEY_FULLSCREEN] ?: true,
            brightness = p[KEY_BRIGHTNESS] ?: -1f,
            bold = p[KEY_BOLD] ?: false,
            showFooter = p[KEY_SHOW_FOOTER] ?: true,
            volumeKeyTurn = p[KEY_VOLUME_KEY_TURN] ?: true,
        )
    }

    suspend fun setReaderSettings(s: ReaderSettings) {
        context.dataStore.edit { p ->
            p[KEY_FONT_SIZE] = s.fontSize
            p[KEY_LINE_HEIGHT] = s.lineHeight
            p[KEY_READER_THEME] = s.theme
            p[KEY_FONT_FAMILY] = s.fontFamily
            p[KEY_PAGE_MODE] = s.pageMode
            p[KEY_MARGIN_H] = s.marginH
            p[KEY_MARGIN_V] = s.marginV
            p[KEY_PARA_SPACING] = s.paragraphSpacing
            p[KEY_FIRST_INDENT] = s.firstLineIndent
            p[KEY_KEEP_SCREEN_ON] = s.keepScreenOn
            p[KEY_FULLSCREEN] = s.fullscreen
            p[KEY_BRIGHTNESS] = s.brightness
            p[KEY_BOLD] = s.bold
            p[KEY_SHOW_FOOTER] = s.showFooter
            p[KEY_VOLUME_KEY_TURN] = s.volumeKeyTurn
        }
    }

    // ---- Bookshelf ----
    private val KEY_SHELF_SORT = stringPreferencesKey("shelf_sort")
    private val KEY_SHELF_LAYOUT = stringPreferencesKey("shelf_layout")

    /**
     * @param sort   recent | added | title
     * @param layout grid | list
     */
    data class ShelfSettings(
        val sort: String = "recent",
        val layout: String = "grid",
    )

    val shelfSettings: Flow<ShelfSettings> = context.dataStore.data.map { p ->
        ShelfSettings(
            sort = p[KEY_SHELF_SORT] ?: "recent",
            layout = p[KEY_SHELF_LAYOUT] ?: "grid",
        )
    }

    suspend fun setShelfSettings(s: ShelfSettings) {
        context.dataStore.edit { p ->
            p[KEY_SHELF_SORT] = s.sort
            p[KEY_SHELF_LAYOUT] = s.layout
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
    private val KEY_TTS_AUTO_GENDER = booleanPreferencesKey("tts_auto_gender")
    private val KEY_TTS_NORMALIZE = booleanPreferencesKey("tts_normalize")
    private val KEY_TTS_ANNOUNCE_CHAPTER = booleanPreferencesKey("tts_announce_chapter")
    private val KEY_TTS_PROSODY_PAUSE = booleanPreferencesKey("tts_prosody_pause")

    private fun unpack(entries: Set<String>): Map<String, String> =
        entries.mapNotNull { entry ->
            val i = entry.indexOf('|')
            if (i > 0) entry.substring(0, i) to entry.substring(i + 1) else null
        }.toMap()

    private fun bookVoices(id: String) = stringSetPreferencesKey("casting_voices_$id")
    private fun bookSpeakers(id: String) = stringSetPreferencesKey("casting_speakers_$id")
    private fun bookDramaMode(id: String) = booleanPreferencesKey("drama_mode_$id")
    private fun bookRecording(id: String) = booleanPreferencesKey("studio_track_$id")
    private fun bookActors(id: String) = stringSetPreferencesKey("studio_actors_$id")

    suspend fun loadActors(id: String): Map<String, String> = try {
        unpack(context.dataStore.data.first()[bookActors(id)].orEmpty())
    } catch (_: IOException) {
        emptyMap()
    }

    suspend fun rememberActors(id: String, voices: Map<String, String>) {
        if (voices.isEmpty()) return
        try {
            context.dataStore.edit { p ->
                val merged = unpack(p[bookActors(id)].orEmpty()) + voices.filterKeys { '|' !in it }
                p[bookActors(id)] = merged.map { (name, voice) -> "$name|$voice" }.takeLast(256).toSet()
            }
        } catch (_: IOException) {
            // The document is already saved, so a cache write must not report export failure.
        }
    }

    suspend fun preferInstalledAudio(id: String) {
        context.dataStore.edit {
            it[bookDramaMode(id)] = true
            it[bookRecording(id)] = true
        }
    }

    suspend fun loadCast(id: String): Map<String, String> = try {
        unpack(context.dataStore.data.first()[bookSpeakers(id)].orEmpty())
    } catch (_: IOException) {
        emptyMap()
    }

    suspend fun saveCast(id: String, cast: Map<String, String>) {
        try {
            context.dataStore.edit { it[bookSpeakers(id)] = cast.map { (name, role) -> "$name|$role" }.toSet() }
        } catch (_: IOException) {
            // Playback can continue with the in-memory cast if storage is temporarily unavailable.
        }
    }

    suspend fun removeCast(id: String) {
        context.dataStore.edit {
            it.remove(bookSpeakers(id))
            it.remove(bookVoices(id))
            it.remove(bookDramaMode(id))
            it.remove(bookRecording(id))
            it.remove(bookActors(id))
        }
    }

    val ttsSettings = ttsSettingsFor(null)

    fun ttsSettingsFor(bookId: String?, defaultDramaMode: Boolean = false): Flow<TtsSettings> = context.dataStore.data.map { p ->
        val roleVoices = unpack((bookId?.let { p[bookVoices(it)] } ?: p[KEY_TTS_ROLE_VOICES]).orEmpty())
        TtsSettings(
            speed = p[KEY_TTS_SPEED] ?: 1.0f,
            pitchBias = p[KEY_TTS_PITCH] ?: 1.0f,
            emotionEnabled = p[KEY_TTS_EMOTION] ?: true,
            rolePlayEnabled = p[KEY_TTS_ROLEPLAY] ?: true,
            dramaMode = bookId?.let { p[bookDramaMode(it)] } ?: defaultDramaMode,
            preferRecording = bookId?.let { p[bookRecording(it)] } ?: true,
            maxRoles = p[KEY_TTS_MAX_ROLES] ?: 4,
            narratorVoiceId = p[KEY_TTS_NARRATOR_VOICE],
            roleVoiceIds = roleVoices,
            autoGenderVoice = p[KEY_TTS_AUTO_GENDER] ?: true,
            normalizeText = p[KEY_TTS_NORMALIZE] ?: true,
            announceChapter = p[KEY_TTS_ANNOUNCE_CHAPTER] ?: true,
            prosodyPause = p[KEY_TTS_PROSODY_PAUSE] ?: true,
        )
    }

    suspend fun setTtsSettings(s: TtsSettings, bookId: String? = null) {
        context.dataStore.edit { p ->
            p[KEY_TTS_SPEED] = s.speed
            p[KEY_TTS_PITCH] = s.pitchBias
            p[KEY_TTS_EMOTION] = s.emotionEnabled
            p[KEY_TTS_ROLEPLAY] = s.rolePlayEnabled
            if (bookId != null) {
                p[bookDramaMode(bookId)] = s.dramaMode
                p[bookRecording(bookId)] = s.preferRecording
            }
            p[KEY_TTS_MAX_ROLES] = s.maxRoles
            if (s.narratorVoiceId == null) p.remove(KEY_TTS_NARRATOR_VOICE)
            else p[KEY_TTS_NARRATOR_VOICE] = s.narratorVoiceId
            p[bookId?.let(::bookVoices) ?: KEY_TTS_ROLE_VOICES] = s.roleVoiceIds.map { (k, v) -> "$k|$v" }.toSet()
            p[KEY_TTS_AUTO_GENDER] = s.autoGenderVoice
            p[KEY_TTS_NORMALIZE] = s.normalizeText
            p[KEY_TTS_ANNOUNCE_CHAPTER] = s.announceChapter
            p[KEY_TTS_PROSODY_PAUSE] = s.prosodyPause
        }
    }
}
