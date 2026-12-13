package com.fullreader.app.tts.studio

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import com.fullreader.app.data.books.Book
import com.fullreader.app.data.format.ParsedBook
import com.fullreader.app.tts.EmotionAnalyzer
import com.fullreader.app.tts.RoleTracker
import com.fullreader.app.tts.Utterance
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class TrackPosition(val elapsedMs: Int, val pack: VoicePack, val characters: List<String>) {
    val durationMs: Int get() = pack.durationMs
}

/** The recording runs continuously, including breaths between cues. We only
 * reposition the audio on an explicit seek, never at a sentence boundary. */
class StudioPlayer private constructor(
    private val media: MediaPlayer,
    val pack: VoicePack,
    private val source: String,
) {
    private val cast = pack.cues.map { it.speaker }.filter { it.isNotBlank() }.distinct()
    private var seeking: Int? = null
    private var requested: Int? = null
    private var released = false
    private var volumeScale = 1f
    var onFailure: (() -> Unit)? = null
    var ended = false
        private set
    var failed = false
        private set

    init {
        media.setOnCompletionListener {
            if (!released && seeking == null && requested == null) ended = true
        }
        media.setOnErrorListener { _, _, _ ->
            if (!released) {
                failed = true
                onFailure?.invoke()
            }
            true
        }
        media.setOnSeekCompleteListener {
            if (!released) {
                val next = requested
                seeking = null
                requested = null
                if (next != null) seek(next)
            }
        }
    }

    val elapsedMs: Int
        get() = requested ?: seeking ?: media.currentPosition.coerceIn(0, pack.durationMs)
    val index: Int get() = pack.atTime(elapsedMs)
    val position get() = TrackPosition(elapsedMs, pack, cast)

    fun utterance(index: Int): Utterance {
        val cue = pack.cues[index]
        return Utterance(
            index, RoleTracker.NARRATOR, cue.speaker.isNotEmpty(),
            source.substring(cue.start, cue.end), cue.start, cue.end,
            EmotionAnalyzer.NEUTRAL.copy(emotion = cue.emotion),
            speaker = cue.speaker.takeIf(String::isNotEmpty),
            inferredSpeaker = cue.inferred,
        )
    }

    fun seek(ms: Int) {
        val target = ms.coerceIn(0, pack.durationMs - 1)
        ended = false
        if (seeking != null) {
            // Coalesce quick taps, but immediately publish the final requested cue.
            requested = target
            return
        }
        seeking = target
        media.seekTo(target.toLong(), MediaPlayer.SEEK_CLOSEST)
    }

    fun seekLine(index: Int) = seek(pack.cues[index.coerceIn(pack.cues.indices)].atMs)

    fun play(speed: Float) {
        media.start()
        changeSpeed(speed)
    }

    fun changeSpeed(speed: Float) {
        // Setting nonzero playback parameters on a paused player resumes it.
        if (media.isPlaying) media.playbackParams = media.playbackParams.setSpeed(speed.coerceIn(0.5f, 2f))
    }

    fun volume(factor: Float) {
        if (!failed && factor != volumeScale) {
            media.setVolume(factor, factor)
            volumeScale = factor
        }
    }
    fun pause() { if (!failed && !ended && media.isPlaying) media.pause() }

    fun release() {
        released = true
        onFailure = null
        media.release()
    }

    companion object {
        suspend fun prepare(context: Context, book: Book, parsed: ParsedBook, chapter: Int): StudioPlayer {
            val player = MediaPlayer()
            try {
                val pack = withContext(Dispatchers.IO) {
                    player.setAudioAttributes(AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    val pack = StudioStore(context).open(book, parsed, chapter, player)
                    player.prepare()
                    require(kotlin.math.abs(player.duration.toLong() - pack.durationMs) < 500) {
                        "音轨与台词时长不符"
                    }
                    pack
                }
                return StudioPlayer(player, pack, parsed.text)
            } catch (error: Throwable) {
                player.release()
                throw error
            }
        }
    }
}
