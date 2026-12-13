package com.fullreader.app.tts

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.media.app.NotificationCompat as MediaNotificationCompat
import androidx.media.session.MediaButtonReceiver
import com.fullreader.app.MainActivity
import com.fullreader.app.R
import com.fullreader.app.data.AppContainer
import com.fullreader.app.data.books.Book
import com.fullreader.app.data.books.ProgressStore
import com.fullreader.app.data.books.ReadingProgress
import com.fullreader.app.data.format.ParsedBook
import com.fullreader.app.data.text.BookTextCache
import com.fullreader.app.tts.studio.StudioPlayer
import com.fullreader.app.tts.studio.StudioStore
import com.fullreader.app.ui.settings.SettingsStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Foreground service that reads the current book aloud.
 *
 * ### Pipeline
 * The reading loop ([readingLoop]) keeps up to [PIPELINE_DEPTH] utterances
 * queued inside the Android TTS engine at once (`QUEUE_ADD`), instead of the
 * old speak-then-await-onDone-then-build-next dance, so there is no dead air
 * between sentences while the next paragraph is analyzed. Two suspending
 * gates replace the old busy-wait: [pauseGate] parks the loop while paused,
 * [slotFreed] parks it while the pipeline is full or draining. Both are
 * plain [CompletableDeferred]s completed from command handlers or from the
 * engine's `onDone`/`onError`/`onStop` callbacks ([handleCompletion]).
 *
 * Everything here — the loop, the command handlers, the engine callbacks —
 * runs on [Dispatchers.Main.immediate], same thread the TTS engine calls
 * back on, so all the mutable state below is touched from a single thread
 * and needs no locking; a command handler only ever runs while the loop
 * coroutine is suspended at one of its two gates.
 *
 * ### Media session / audio focus
 * A [MediaSessionCompat] exposes play/pause/stop/skip/seek to the lock
 * screen, headset buttons and Bluetooth; [MediaButtonReceiver] routes
 * hardware button intents into it. [AudioFocusRequest] + a real
 * [AudioManager.OnAudioFocusChangeListener] pause (never duck — ducked
 * speech is unintelligible) when something else needs the output, and a
 * noisy-audio receiver pauses when headphones are unplugged.
 */
class TtsReadingService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var container: AppContainer
    private lateinit var engine: TtsEngine
    private lateinit var progressStore: ProgressStore
    private lateinit var settingsStore: SettingsStore
    private lateinit var wakeLock: PowerManager.WakeLock
    private lateinit var mediaSession: MediaSessionCompat
    private lateinit var sleepTimer: SleepTimer

    private var bookId: String? = null
    private var title = ""
    private var text = ""
    private var textLength = 0
    private var chapterCount = 0
    private var parsedBook: ParsedBook? = null
    private var recordedChapters = emptySet<Int>()
    private val failedRecordings = mutableSetOf<Int>()
    /** The text pipeline must drain before switching to a continuous recording. */
    private var nextRecording: Int? = null
    private var recording: StudioPlayer? = null
    private var startPaused = false

    private var tracker = RoleTracker(maxRoles = 4)
    private var currentSettings = TtsSettings()
    private var availableVoices: List<TtsVoice> = emptyList()
    /** Role keys whose assigned voice id is shared with another role. */
    private var sharedVoiceRoles: Set<String> = emptySet()
    private var automaticVoices: Map<String, String> = emptyMap()

    // ---- pipeline state (see class doc) ----
    private val pending = ArrayDeque<Utterance>()           // built, not yet handed to the engine
    private val inFlightIds = ArrayDeque<String>()          // real-utterance ids sent, not yet done (FIFO)
    private val idToUtterance = HashMap<String, Utterance>()
    private val silenceIds = HashSet<String>()              // prosody-pause ids sent, not yet done
    private val watchdogs = HashMap<String, Job>()
    private var playingUtterance: Utterance? = null         // onStart fired, onDone/onError not yet
    /** The user-visible cursor; unlike [offset], it never points at pre-read text. */
    private var cursorUtterance: Utterance? = null
    /** Exact audible position to save when no sentence is actively speaking. */
    private var playbackOffset = 0L
    /** Recently started utterances so previous-sentence can cross paragraph boundaries. */
    private val utteranceHistory = ArrayDeque<Utterance>()
    private var queueDepth = 0                              // real utterances + silences outstanding

    private var offset = 0L
    private var seq = 0
    private var lastAnnouncedChapter = -1
    private var lastRoleCount = 0

    private var sleepArmedChapter = -1
    private var sleepStopArmed = false

    private var isRunning = false
    private var engineGate: CompletableDeferred<Boolean>? = null
    private var nextBook: Intent? = null
    private var playbackError: String? = null
    private var engineSequence = 0L
    private var isPaused = false
    private var stopRequested = false
    private var pauseGate: CompletableDeferred<Unit>? = null
    private var slotFreed: CompletableDeferred<Unit>? = null

    private var audioFocusRequest: AudioFocusRequest? = null
    private var autoPausedByFocusLoss = false
    private var noisyReceiverRegistered = false

    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> stopReading()
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                // Speech ducked under another voice is unintelligible, so a
                // "can duck" loss is treated exactly like a full transient
                // loss: pause, and remember to resume on regain.
                if (isRunning && !isPaused) {
                    autoPausedByFocusLoss = true
                    pause()
                }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                if (autoPausedByFocusLoss) {
                    autoPausedByFocusLoss = false
                    resume()
                }
            }
        }
    }

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && isRunning && !isPaused) {
                pause()
            }
        }
    }

    // -------------------------------------------------------------- lifecycle

    override fun onCreate() {
        super.onCreate()
        container = AppContainer.get(this)
        progressStore = container.progressStore
        settingsStore = SettingsStore(this)
        engine = TtsEngine(this)
        engine.onUtteranceStart = { id -> scope.launch { handleStart(id) } }
        engine.onUtteranceDone = { id -> scope.launch { handleCompletion(id) } }
        engine.onUtteranceError = { id -> scope.launch {
            if (id in idToUtterance && !isPaused && !stopRequested) {
                playbackError = "语音引擎无法播放当前音色，请更换音色或安装对应的语音数据。"
                stopReading()
            } else handleCompletion(id)
        } }
        wakeLock = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "FullReader:TTS")
        sleepTimer = SleepTimer(scope)
        sleepTimer.onExpire = { stopReading() }
        sleepTimer.onTick = { updateStatus(null) }
        setupMediaSession()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == Intent.ACTION_MEDIA_BUTTON) {
            runCatching { MediaButtonReceiver.handleIntent(mediaSession, intent) }
            return START_NOT_STICKY
        }
        when (intent?.action) {
            TtsCommands.ACTION_START -> {
                if (isRunning) {
                    if (intent.getStringExtra(TtsCommands.EXTRA_BOOK_ID) != bookId) {
                        nextBook = intent
                        stopReading()
                    }
                    return START_NOT_STICKY
                }
                bookId = intent.getStringExtra(TtsCommands.EXTRA_BOOK_ID)
                if (!intent.getBooleanExtra(TtsCommands.EXTRA_CONTINUE_SESSION, false)) failedRecordings.clear()
                title = intent.getStringExtra(TtsCommands.EXTRA_TITLE) ?: ""
                offset = intent.getLongExtra(TtsCommands.EXTRA_START_OFFSET, 0L)
                currentSettings = TtsCommands.settingsFrom(intent)
                startPaused = intent.getBooleanExtra(TtsCommands.EXTRA_START_PAUSED, false)
                tracker = RoleTracker(maxRoles = currentSettings.maxRoles)
                lastRoleCount = 0
                applyEngineSettings(currentSettings)
                startForegroundCompat()
                TtsStatusHolder.update(TtsStatus(bookId = bookId, title = title, preparing = true))
                scope.launch { startReading() }
            }
            TtsCommands.ACTION_PAUSE -> pause()
            TtsCommands.ACTION_RESUME -> resume()
            TtsCommands.ACTION_TOGGLE -> toggle()
            TtsCommands.ACTION_STOP -> { nextBook = null; stopReading() }
            TtsCommands.ACTION_SKIP_FORWARD -> skipForward()
            TtsCommands.ACTION_SKIP_BACK -> skipBack()
            TtsCommands.ACTION_NEXT_CHAPTER -> nextChapterCmd()
            TtsCommands.ACTION_PREV_CHAPTER -> prevChapterCmd()
            TtsCommands.ACTION_UPDATE_SETTINGS ->
                applySettings(TtsCommands.settingsFrom(intent, currentSettings))
            TtsCommands.ACTION_SLEEP_TIMER -> handleSleepTimerCommand(intent)
            TtsCommands.ACTION_SEEK ->
                seekTo(intent.getLongExtra(TtsCommands.EXTRA_START_OFFSET, offset))
            TtsCommands.ACTION_SEEK_TRACK ->
                seekRecording(intent.getIntExtra(TtsCommands.EXTRA_TRACK_MS, 0))
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        recording?.release()
        recording = null
        engine.onUtteranceStart = null
        engine.onUtteranceDone = null
        engine.onUtteranceError = null
        engine.shutdown()
        cancelAllWatchdogs()
        sleepTimer.cancel()
        unregisterNoisyReceiver()
        releaseAudioFocus()
        runCatching { mediaSession.release() }
        if (wakeLock.isHeld) runCatching { wakeLock.release() }
        scope.cancel()
        super.onDestroy()
    }

    // ------------------------------------------------------------------ loop

    private suspend fun startReading() {
        if (isRunning) return
        isRunning = true
        stopRequested = false
        playbackError = null
        isPaused = startPaused
        resetSessionState()

        val id = bookId
        val book = id?.let { container.bookRepository.getBook(it) }
        if (book == null) { isRunning = false; failStart("找不到这本书"); return }
        val parsed = BookTextCache.load(book, container.bookRepository)
        if (parsed == null) { isRunning = false; failStart("无法解析书籍内容"); return }
        if (parsed.text.isBlank()) { isRunning = false; failStart("这本书没有可朗读的文字"); return }

        text = parsed.text
        textLength = text.length
        chapterCount = parsed.chapters.size
        parsedBook = parsed
        if (offset !in 0L until textLength.toLong()) offset = 0L
        playbackOffset = offset
        recordedChapters = withContext(Dispatchers.IO) { StudioStore(this@TtsReadingService).recordedChapters(book) }
        if (stopRequested) { finishReading(); return }
        val startChapter = chapterOf(offset.toInt())
        if (sleepTimer.atChapterEnd) sleepArmedChapter = startChapter
        if (usesRecording(startChapter)) {
            playStudioTrack(book, parsed)
            return
        }

        val ready = prepareEngine()
        if (stopRequested) { finishReading(); return }
        if (!ready) {
            isRunning = false
            failStart(if (startChapter in failedRecordings)
                "本章配音损坏，系统语音也无法启动。请重新导入配音包或启用系统语音。"
            else if (currentSettings.playRecording && recordedChapters.isNotEmpty())
                "第 ${startChapter + 1} 章还没有配音。请导入配音包，或在系统设置中启用语音引擎。"
            else "语音引擎初始化失败，请检查系统语音设置。",
                atSpeechCursor = true)
            return
        }
        availableVoices = engine.listVoices()
        if (!selectNarrator(currentSettings)) {
            isRunning = false
            if (startChapter in failedRecordings) {
                failStart("本章配音不可用，系统也缺少适合本书的离线语音。请重新导入配音包或安装语音。",
                    atSpeechCursor = true)
            } else if (currentSettings.playRecording && recordedChapters.isNotEmpty()) {
                failStart("第 ${startChapter + 1} 章还没有配音，手机也缺少适用的离线语音。可导入本章配音，或安装系统语音。",
                    atSpeechCursor = true)
            } else {
                failStart("缺少适合本书的离线语音。请在系统语音设置中安装语音，或在旁白音色中手动选择。",
                    atSpeechCursor = true)
            }
            return
        }
        tracker.restore(settingsStore.loadCast(book.id))
        if (currentSettings.rolePlayEnabled) {
            tracker.prepareScene(text, offset.toInt())
            settingsStore.saveCast(book.id, tracker.snapshot())
        }
        lastRoleCount = tracker.roleCount
        if (book.isSample) automaticVoices = VoiceCasting.rainSceneCast(tracker.badges)
        setRoleVoices(resolvedRoleVoices(currentSettings))

        // The whole loop is wrapped so a stray exception or an early return
        // still releases the wakelock / audio focus / notification exactly
        // once, from one place.
        try {
            requestAudioFocus()
            registerNoisyReceiver()
            if (isPaused) {
                preparePausedCursor()
                updateStatus(cursorUtterance)
            }
            readingLoop()
        } catch (e: Exception) {
            Log.e(TAG, "reading loop crashed", e)
            playbackError = "朗读中断，请重试"
            stopRequested = true
        } finally {
            finishReading()
        }
    }

    /** Bind once, without waiting or dispatching any speech. A playing track
     * can use its last few seconds to cover the OS service's cold start. */
    private fun beginEngineInit(): CompletableDeferred<Boolean> {
        engineGate?.let { return it }
        val gate = CompletableDeferred<Boolean>()
        engineGate = gate
        engine.onReady = { ok -> gate.complete(ok) }
        try {
            engine.init()
        } catch (e: RuntimeException) {
            Log.w(TAG, "System speech initialization failed", e)
            gate.complete(false)
        }
        return gate
    }

    private suspend fun prepareEngine(): Boolean {
        if (engine.ready) {
            engineGate = null
            engine.onReady = null
            return true
        }
        val gate = beginEngineInit()
        return try {
            withTimeoutOrNull(12_000L) { gate.await() } == true
        } finally {
            engineGate = null
            engine.onReady = null
        }
    }

    private suspend fun playStudioTrack(book: Book, parsed: ParsedBook) {
        val chapter = chapterOf(offset.toInt())
        try {
            val player = StudioPlayer.prepare(this, book, parsed, chapter)
            recording = player
            player.onFailure = { pauseGate?.complete(Unit) }
            if (stopRequested) return
            requestAudioFocus()
            registerNoisyReceiver()
            if (!wakeLock.isHeld) wakeLock.acquire(3 * 60 * 60 * 1000L)
            val line = player.pack.atOffset(offset)
            if (line != 0) player.seekLine(line)
            syncRecordingCue(player, force = true)
            if (!isPaused) player.play(currentSettings.speed)
            val nextNeedsSpeech = chapter + 1 < chapterCount && !usesRecording(chapter + 1)
            while (!stopRequested && !player.ended && !player.failed) {
                if (isPaused) {
                    val gate = CompletableDeferred<Unit>()
                    pauseGate = gate
                    gate.await()
                } else {
                    syncRecordingCue(player)
                    if (nextNeedsSpeech && !sleepTimer.atChapterEnd && !engine.ready && engineGate == null &&
                        player.pack.durationMs - player.elapsedMs <= 5000 * currentSettings.speed) {
                        beginEngineInit()
                    }
                    delay(80)
                }
            }
            if (player.failed) error("音频解码失败")
            if (!stopRequested && player.ended) {
                val section = parsed.chapters[chapter]
                playbackOffset = section.charOffset + section.charLength
                val next = parsed.chapters.getOrNull(chapter + 1)
                if (sleepTimer.atChapterEnd) {
                    sleepStopArmed = true
                } else if (next != null) {
                    // Continue into the next chapter, returning to system
                    // speech when that chapter has no local recording.
                    restartSource(next.charOffset, currentSettings)
                }
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            stopRequested = true
            throw cancelled
        } catch (e: Exception) {
            if (!stopRequested) {
                Log.w(TAG, "Could not play chapter recording", e)
                // Quarantine only this chapter and only for this session.
                // Resume at the last audible sentence, not the decoder's read-ahead.
                failedRecordings.add(chapter)
                restartSource(currentPlaybackOffset(), currentSettings)
            }
        } finally {
            finishReading()
        }
    }

    private fun syncRecordingCue(player: StudioPlayer, force: Boolean = false) {
        val index = player.index
        if (force || cursorUtterance?.index != index) {
            val line = player.utterance(index)
            cursorUtterance = line
            playbackOffset = line.start.toLong()
            updateStatus(line)
        } else {
            val status = TtsStatusHolder.state.value ?: return
            val position = player.position
            if (status.track?.elapsedMs?.div(250) != position.elapsedMs / 250) {
                TtsStatusHolder.update(status.copy(track = position))
            }
        }
        player.volume(fadeVolumeScale())
    }

    private fun seekRecording(ms: Int) {
        val player = recording ?: return
        player.seek(ms)
        syncRecordingCue(player, force = true)
    }

    private fun usesRecording(chapter: Int, settings: TtsSettings = currentSettings): Boolean =
        settings.playRecording && chapter in recordedChapters && chapter !in failedRecordings

    private fun restartSource(target: Long, settings: TtsSettings) {
        val id = bookId ?: return
        nextBook = TtsCommands.startIntent(this, id, title, target, settings)
            .putExtra(TtsCommands.EXTRA_START_PAUSED, isPaused)
            .putExtra(TtsCommands.EXTRA_CONTINUE_SESSION, true)
        stopReading()
    }

    private fun resetSessionState() {
        seq = 0
        automaticVoices = emptyMap()
        pending.clear()
        inFlightIds.clear()
        idToUtterance.clear()
        silenceIds.clear()
        cancelAllWatchdogs()
        playingUtterance = null
        cursorUtterance = null
        playbackOffset = offset
        utteranceHistory.clear()
        queueDepth = 0
        lastAnnouncedChapter = -1
        lastRoleCount = 0
        sleepStopArmed = false
        nextRecording = null
        recordedChapters = emptySet()
    }

    private suspend fun readingLoop() {
        while (!stopRequested) {
            if (isPaused) {
                val gate = CompletableDeferred<Unit>()
                pauseGate = gate
                gate.await()
                continue
            }
            // `pending` can be non-empty even after the text source itself is
            // exhausted (real EOF, or a sleep-timer chapter boundary) — e.g.
            // right after a pause/resume re-queues what was in flight. Only
            // treat the loop as drained once BOTH are true, so pre-boundary
            // content already built always gets a chance to play out.
            val sourceExhausted = pending.isEmpty() && isTextSourceExhausted()
            // Do not speak the next chapter speculatively. A late "stop at
            // chapter end" command must still work during the very last line.
            val betweenChapters = pending.isEmpty() && queueDepth > 0 &&
                chapterOf(offset.toInt()) != chapterOf(currentPlaybackOffset().toInt())
            if (!sourceExhausted && !betweenChapters && queueDepth < PIPELINE_DEPTH) {
                val u = nextPendingUtterance()
                if (u != null) sendToEngine(u)
                continue
            }
            if (sourceExhausted && queueDepth == 0) {
                val next = nextRecording
                if (next != null) {
                    if (sleepTimer.atChapterEnd && sleepArmedChapter != next) sleepStopArmed = true
                    else parsedBook?.chapters?.getOrNull(next)?.let { restartSource(it.charOffset, currentSettings) }
                }
                break
            }
            // Pipeline full, or draining the tail with nothing left to add —
            // wait for the next onDone/onError/onStop to free a slot.
            val gate = CompletableDeferred<Unit>()
            slotFreed = gate
            gate.await()
        }
    }

    /** True once nothing more could ever be pulled into [pending]. */
    private fun isTextSourceExhausted(): Boolean = sleepStopArmed || nextRecording != null || offset >= textLength

    /**
     * Pull the next utterance to hand to the engine, building further
     * paragraphs from [text] as needed (each call advances [offset], so this
     * always terminates even through long runs of blank lines). Returns null
     * only when there is nothing left to read right now — either the book is
     * exhausted, or the sleep timer just armed a stop at this chapter
     * boundary ([sleepStopArmed]).
     */
    private fun nextPendingUtterance(): Utterance? {
        if (pending.isEmpty() && !appendNextParagraph()) return null
        return pending.removeFirst()
    }

    /** Extend the tail even if the paused sentence itself is still pending. */
    private fun appendNextParagraph(): Boolean {
        while (!isTextSourceExhausted()) {
            if (!wakeLock.isHeld) runCatching { wakeLock.acquire(60 * 60 * 1000L) }
            val chapter = chapterOf(offset.toInt())
            val chapters = parsedBook?.chapters
            val result = AloudBuilder.buildParagraph(
                text, offset.toInt(), tracker, seq,
                normalize = currentSettings.normalizeText,
                rolePlay = currentSettings.rolePlayEnabled,
                dramaMode = currentSettings.dramaMode,
                distinctVoiceRoles = engine.roleVoiceIds.keys - sharedVoiceRoles,
                chapterIndex = chapter,
                chapterStart = chapters?.getOrNull(chapter)?.charOffset?.toInt() ?: 0,
                chapterEnd = chapters?.getOrNull(chapter + 1)?.charOffset?.toInt() ?: textLength,
            )
            seq += result.utterances.size
            if (result.utterances.isEmpty()) {
                offset = result.endOffset.toLong()
                continue
            }

            val firstStart = result.utterances.first().start
            val newChapter = chapterOf(firstStart)
            if (sleepTimer.atChapterEnd && sleepArmedChapter >= 0 && newChapter != sleepArmedChapter) {
                // Crossed out of the chapter the sleep timer was armed for —
                // stop pulling more text and let the already-queued tail of
                // that chapter finish playing naturally.
                sleepStopArmed = true
                return false
            }
            if (usesRecording(newChapter)) {
                nextRecording = newChapter
                return false
            }
            offset = result.endOffset.toLong()
            maybeAnnounceChapter(newChapter, firstStart)
            pending.addAll(result.utterances)
            refreshRoleVoicesIfChanged()
            return true
        }
        return false
    }

    private fun maybeAnnounceChapter(chapterIndex: Int, atOffset: Int) {
        if (!currentSettings.announceChapter) return
        val chapters = parsedBook?.chapters ?: return
        if (chapterIndex !in chapters.indices || chapterIndex == lastAnnouncedChapter) return
        val chapterTitle = chapters[chapterIndex].title.trim()
        // Parser placeholders such as “正文” are not useful narration.  Also
        // do not announce a title which is already the next text to be read.
        lastAnnouncedChapter = chapterIndex
        if (chapterTitle.isBlank() || chapterTitle in GENERIC_CHAPTER_TITLES ||
            text.startsWith(chapterTitle, atOffset)) return
        pending.add(
            Utterance(
                index = seq++,
                role = RoleTracker.NARRATOR,
                isDialogue = false,
                text = chapterTitle,
                start = atOffset,
                end = atOffset,
                emotion = EmotionAnalyzer.NEUTRAL,
                speaker = null,
                spokenText = chapterTitle,
            )
        )
    }

    private fun refreshRoleVoicesIfChanged() {
        if (tracker.roleCount == lastRoleCount) return
        lastRoleCount = tracker.roleCount
        setRoleVoices(resolvedRoleVoices(currentSettings))
        val id = bookId ?: return
        val cast = tracker.snapshot()
        scope.launch { settingsStore.saveCast(id, cast) }
    }

    // -------------------------------------------------------- engine pipeline

    private fun sendToEngine(u: Utterance) {
        val sequence = engineSequence++
        val id = "utt-$sequence"
        idToUtterance[id] = u
        inFlightIds.addLast(id)
        queueDepth++
        scheduleWatchdog(id, u)
        val style = effectiveEmotion(u)
        engine.speak(u.spokenText, id, u.role, style)
        if (!stopRequested && currentSettings.prosodyPause && style.pauseAfterMs > 0) {
            val silId = "sil-$sequence"
            silenceIds += silId
            queueDepth++
            scheduleSilenceWatchdog(silId, style.pauseAfterMs)
            engine.silence(style.pauseAfterMs, silId)
        }
    }

    /** Called from [TtsEngine.onUtteranceStart] — the sentence is now audible. */
    private fun handleStart(id: String) {
        val u = idToUtterance[id] ?: return // silence ids don't report status
        playingUtterance = u
        cursorUtterance = u
        playbackOffset = u.start.toLong()
        recordUtteranceStart(u)
        updateStatus(u)
    }

    /** Called from onDone/onError/onStop — frees a pipeline slot either way. */
    private fun handleCompletion(id: String) {
        watchdogs.remove(id)?.cancel()
        val completed = idToUtterance.remove(id)
        val wasUtterance = completed != null
        val wasSilence = if (!wasUtterance) silenceIds.remove(id) else false
        if (!wasUtterance && !wasSilence) return // stale callback after a manual flush
        inFlightIds.remove(id)
        if (wasUtterance && playingUtterance === completed) {
            playingUtterance = null
        }
        if (wasUtterance && cursorUtterance === completed) {
            // A prosody pause can follow a completed utterance.  Its source
            // cursor must remain at the audible end, never at read-ahead.
            playbackOffset = completed.end.toLong()
        }
        queueDepth = (queueDepth - 1).coerceAtLeast(0)
        slotFreed?.let { if (!it.isCompleted) it.complete(Unit) }
    }

    /** Apply casting and sleep-timer adjustments after the user's emotion preference. */
    private fun effectiveEmotion(u: Utterance): EmotionStyle {
        var style = if (currentSettings.emotionEnabled) u.emotion else EmotionAnalyzer.NEUTRAL
        if (u.role in sharedVoiceRoles) {
            style = style.copy(pitch = style.pitch + engine.pitchOffsetFor(u.role))
        }
        return applyFade(style)
    }

    private fun applyFade(style: EmotionStyle): EmotionStyle {
        val scale = fadeVolumeScale()
        return if (scale >= 0.999f) style else style.copy(volume = (style.volume * scale).coerceIn(0.05f, 1f))
    }

    /** Linear volume ramp over the last [FADE_WINDOW_SEC] seconds of a minutes-based timer. */
    private fun fadeVolumeScale(): Float {
        if (!sleepTimer.isArmed || sleepTimer.atChapterEnd) return 1f
        val remain = sleepTimer.remainingSec
        return if (remain in 0..FADE_WINDOW_SEC) {
            (0.15f + (0.85f / FADE_WINDOW_SEC) * remain).coerceIn(0.15f, 1f)
        } else 1f
    }

    private fun wakeSlotGate() {
        slotFreed?.let { if (!it.isCompleted) it.complete(Unit) }
    }

    // ----------------------------------------------------------- timeouts

    /** A slow long sentence at a low rate can legitimately take a while; a
     *  fixed timeout either aborts it early or, if generous, hangs forever
     *  on a genuinely stuck engine. Scale with length and rate instead. */
    private fun computeTimeoutMs(charCount: Int, effectiveRate: Float): Long {
        val rate = effectiveRate.coerceAtLeast(0.1f)
        val estimate = (charCount.coerceAtLeast(1) * 260.0 / rate).toLong()
        return estimate.coerceIn(15_000L, 180_000L)
    }

    private fun scheduleWatchdog(id: String, u: Utterance) {
        val rate = engine.baseSpeed * (if (currentSettings.emotionEnabled) u.emotion.rate else 1f)
        val timeout = computeTimeoutMs(u.spokenText.length, rate)
        watchdogs[id] = scope.launch {
            delay(timeout)
            Log.w(TAG, "utterance $id timed out after ${timeout}ms; forcing completion")
            handleCompletion(id)
        }
    }

    private fun scheduleSilenceWatchdog(id: String, ms: Int) {
        val timeout = (ms + 5_000L).coerceAtLeast(5_000L)
        watchdogs[id] = scope.launch {
            delay(timeout)
            handleCompletion(id)
        }
    }

    private fun cancelAllWatchdogs() {
        watchdogs.values.forEach { it.cancel() }
        watchdogs.clear()
    }

    // ------------------------------------------------------------- commands

    private fun pause() {
        if (!isRunning || isPaused) return
        recording?.let { player ->
            player.pause()
            isPaused = true
            syncRecordingCue(player, force = true)
            return
        }
        val queued = preparedUtterances()
        isPaused = true
        // Invalidate ids before stop(): onStop/onError from the flushed
        // Android queue must not mutate the newly paused cursor.
        replacePreparedUtterances(queued)
        engine.stop()
        cursorUtterance = queued.firstOrNull() ?: cursorUtterance
        cursorUtterance?.let {
            playbackOffset = it.start.toLong()
            recordUtteranceStart(it)
        }
        wakeSlotGate()
        updateStatus(cursorUtterance)
    }

    private fun resume() {
        if (!isRunning || !isPaused) return
        isPaused = false
        recording?.play(currentSettings.speed)
        pauseGate?.let { if (!it.isCompleted) it.complete(Unit) }
        pauseGate = null
        updateStatus(null)
    }

    private fun toggle() {
        if (!isRunning) return
        if (isPaused) resume() else pause()
    }

    /**
     * Move to exactly the next sentence.  Silence is queued separately by
     * Android TTS, so work only with real utterances: next pressed during an
     * inter-sentence pause must not jump two sentences.
     */
    private fun skipForward() {
        if (!isRunning) return
        recording?.let { player ->
            if (player.index == player.pack.cues.lastIndex) {
                if (player.pack.chapter + 1 < chapterCount) nextChapterCmd()
                return
            }
            player.seekLine(player.index + 1)
            syncRecordingCue(player, force = true)
            return
        }
        var queued = preparedUtterances()
        val current = cursorUtterance ?: playingUtterance ?: queued.firstOrNull()
        val currentIndex = current?.let { indexOfUtterance(queued, it) } ?: -1
        // If the sentence already ended and only its configured silence is
        // playing, the first queued sentence is the target (not its successor).
        val targetIndex = currentIndex + 1
        if (queued.getOrNull(targetIndex) == null && appendNextParagraph()) {
            queued = preparedUtterances()
        }
        val target = queued.getOrNull(targetIndex) ?: run {
            if (nextRecording != null) nextChapterCmd()
            return
        }
        replacePreparedUtterances(queued.drop(targetIndex))
        engine.stop()
        cursorUtterance = target
        playbackOffset = target.start.toLong()
        // A paused target has not emitted onStart yet, but it must still be
        // a valid predecessor if the user immediately presses previous.
        recordUtteranceStart(target)
        wakeSlotGate()
        updateStatus(target)
    }

    /** Go back one audible sentence, including a sentence in the prior paragraph. */
    private fun skipBack() {
        if (!isRunning) return
        recording?.let { player ->
            player.seekLine(player.index - 1)
            syncRecordingCue(player, force = true)
            return
        }
        val queued = preparedUtterances()
        val current = cursorUtterance ?: playingUtterance ?: queued.firstOrNull() ?: return
        val target = previousUtterance(current) ?: current
        val targetIndex = indexOfUtterance(queued, target)
        val replay = when {
            targetIndex >= 0 -> queued.drop(targetIndex)
            target != current && indexOfUtterance(queued, current) < 0 -> listOf(target, current) + queued
            else -> listOf(target) + queued
        }
        replacePreparedUtterances(replay)
        engine.stop()
        cursorUtterance = target
        playbackOffset = target.start.toLong()
        trimHistoryAfter(target)
        wakeSlotGate()
        updateStatus(target)
    }

    private fun nextChapterCmd() {
        val chapters = parsedBook?.chapters ?: return
        if (!isRunning || chapters.isEmpty()) return
        val cur = chapterOf(currentPlaybackOffset().toInt())
        val idx = (cur + 1).coerceAtMost(chapters.size - 1)
        jumpTo(chapters[idx].charOffset)
    }

    private fun prevChapterCmd() {
        val chapters = parsedBook?.chapters ?: return
        if (!isRunning || chapters.isEmpty()) return
        val cur = chapterOf(currentPlaybackOffset().toInt())
        val idx = (cur - 1).coerceAtLeast(0)
        jumpTo(chapters[idx].charOffset)
    }

    private fun seekTo(target: Long) = jumpTo(target)

    /** Flush the engine, drop everything queued, and resume reading from [target]. */
    private fun jumpTo(target: Long) {
        if (!isRunning) return
        recording?.let { player ->
            val chapter = chapterOf(target.toInt())
            if (chapter == player.pack.chapter) {
                player.seekLine(player.pack.atOffset(target))
                syncRecordingCue(player, force = true)
            } else restartSource(target, currentSettings)
            return
        }
        if (usesRecording(chapterOf(target.toInt()))) {
            restartSource(target, currentSettings)
            return
        }
        resetFutureFrom(target)
    }

    /**
     * Drops analysis produced under a prior role-play/drama mode and lets the
     * loop build again from the sentence currently audible to the user.  The
     * pause gate remains closed when paused, so this does not start speech.
     */
    private fun rebuildFutureFromPlaybackCursor() {
        resetFutureFrom(currentPlaybackOffset())
    }

    /** Reset queue/source state from an audible document position without changing pause state. */
    private fun resetFutureFrom(requestedTarget: Long) {
        val target = requestedTarget.coerceIn(0L, textLength.toLong())
        tracker.endExchange()
        replacePreparedUtterances(emptyList())
        engine.stop()
        cursorUtterance = null
        offset = target
        playbackOffset = target
        utteranceHistory.clear()
        sleepStopArmed = false
        nextRecording = null
        if (sleepTimer.atChapterEnd) sleepArmedChapter = chapterOf(target.toInt())
        preparePausedCursor()
        wakeSlotGate()
        updateStatus(cursorUtterance)
    }

    /** Build one target sentence while paused, but never hand it to the engine. */
    private fun preparePausedCursor() {
        if (!isPaused || pending.isNotEmpty()) return
        val target = nextPendingUtterance() ?: return
        pending.addFirst(target)
        cursorUtterance = target
        playbackOffset = target.start.toLong()
        recordUtteranceStart(target)
    }

    /** All real utterances recoverable after an engine flush, in playback order. */
    private fun preparedUtterances(): List<Utterance> = buildList {
        inFlightIds.mapNotNullTo(this) { idToUtterance[it] }
        addAll(pending)
    }

    /** Clears ids before [TtsEngine.stop] so stale callbacks cannot affect a new queue. */
    private fun replacePreparedUtterances(utterances: List<Utterance>) {
        cancelAllWatchdogs()
        inFlightIds.clear(); idToUtterance.clear(); silenceIds.clear()
        playingUtterance = null; queueDepth = 0
        pending.clear()
        pending.addAll(utterances)
    }

    private fun indexOfUtterance(utterances: List<Utterance>, target: Utterance): Int =
        utterances.indexOfFirst { it.index == target.index }

    private fun recordUtteranceStart(u: Utterance) {
        if (utteranceHistory.lastOrNull()?.index != u.index) utteranceHistory.addLast(u)
        while (utteranceHistory.size > HISTORY_LIMIT) utteranceHistory.removeFirst()
    }

    private fun previousUtterance(current: Utterance): Utterance? {
        var foundCurrent = false
        for (u in utteranceHistory.reversed()) {
            if (!foundCurrent && u.index == current.index) foundCurrent = true
            else if (foundCurrent) return u
        }
        return null
    }

    private fun trimHistoryAfter(target: Utterance) {
        while (utteranceHistory.isNotEmpty() && utteranceHistory.last().index != target.index) {
            utteranceHistory.removeLast()
        }
    }

    private fun currentPlaybackOffset(): Long =
        // [playbackOffset] advances to the end only after a sentence actually
        // completes; a paused/selected target stores that sentence's start.
        playbackOffset.coerceIn(0L, textLength.toLong())

    private fun stopReading() {
        val hadSession = isRunning
        stopRequested = true
        recording?.pause()
        // Completion callbacks from this flush are deliberately stale.
        replacePreparedUtterances(emptyList())
        engine.stop()
        pauseGate?.let { if (!it.isCompleted) it.complete(Unit) }
        wakeSlotGate()
        // A pending warm-up belongs to the next chapter as well. Only wake
        // the interrupted waiter when stopping, or cancelling system speech.
        if (recording == null || nextBook == null) engineGate?.complete(false)
        if (!hadSession) {
            engine.onReady = null
            // No active session (already finished / never started) — make
            // sure nothing lingers.
            TtsStatusHolder.clear()
            stopForegroundCompat()
            stopSelf()
        }
    }

    private fun speechFailure(message: String): TtsStatus {
        val position = currentPlaybackOffset()
        val chapter = chapterOf(position.toInt())
        return TtsStatus(
            bookId = bookId, title = title, error = message, offset = position,
            chapterIndex = chapter, chapterCount = chapterCount, chapterStopped = true,
            systemSpeechError = chapter !in failedRecordings,
        )
    }

    private fun failStart(message: String, atSpeechCursor: Boolean = false) {
        if (atSpeechCursor) {
            // The next chapter may fail before the engine has emitted its first
            // onStart callback. Commit its cursor even when the screen is off.
            saveProgress(flush = true)
            TtsStatusHolder.update(speechFailure(message))
        } else {
            TtsStatusHolder.update(TtsStatus(bookId = bookId, title = title, error = message))
        }
        if (startNextBook()) return
        stopForegroundCompat()
        stopSelf()
    }

    private fun finishReading() {
        val sleepTarget = if (!stopRequested && sleepStopArmed)
            parsedBook?.chapters?.getOrNull(sleepArmedChapter + 1)?.charOffset else null
        val finishedNaturally = !stopRequested && sleepTarget == null
        recording?.release()
        recording = null
        // Clear callback ownership before flushing the Android TTS queue.
        replacePreparedUtterances(emptyList())
        engine.stop()
        unregisterNoisyReceiver()
        val switchingSource = nextBook?.getStringExtra(TtsCommands.EXTRA_BOOK_ID) == bookId && bookId != null
        if (!switchingSource) sleepTimer.cancel()
        if (playbackError != null) {
            TtsStatusHolder.update(speechFailure(requireNotNull(playbackError)))
        } else if (sleepTarget != null) {
            // Account for trailing whitespace after the last spoken sentence.
            // Keep the open reader on the same page as the persisted resume point.
            playbackOffset = sleepTarget
            TtsStatusHolder.update(TtsStatus(
                bookId = bookId, title = title, chapterStopped = true, offset = sleepTarget,
                chapterIndex = chapterOf(sleepTarget.toInt()), chapterCount = chapterCount,
            ))
        } else if (finishedNaturally) {
            playbackOffset = textLength.toLong()
            val prev = TtsStatusHolder.state.value
            TtsStatusHolder.update(
                (prev ?: TtsStatus(bookId = bookId, title = title)).copy(
                    isPlaying = false, isPaused = false, isFinished = true, preparing = false,
                    positionInBook = 1f,
                    sleepPresetMinutes = -1, sleepAtChapterEnd = false, sleepRemainingSec = -1,
                    track = null,
                )
            )
        } else {
            TtsStatusHolder.clear()
        }
        saveProgress(flush = true)
        releaseAudioFocus()
        if (wakeLock.isHeld) runCatching { wakeLock.release() }
        isRunning = false
        runCatching {
            mediaSession.setPlaybackState(
                PlaybackStateCompat.Builder().setActions(MEDIA_SESSION_ACTIONS)
                    .setState(PlaybackStateCompat.STATE_STOPPED, 0, 0f).build()
            )
            mediaSession.isActive = false
        }
        if (!startNextBook()) {
            stopForegroundCompat()
            stopSelf()
        }
    }

    private fun startNextBook(): Boolean {
        val request = nextBook ?: return false
        nextBook = null
        onStartCommand(request, 0, 0)
        return true
    }

    private fun selectNarrator(s: TtsSettings): Boolean {
        val book = parsedBook ?: return false
        val language = if (book.formatName in setOf("TXT", "PDF") &&
            book.text.take(3000).let { sample -> sample.count { it in '一'..'鿿' } == 0 && sample.count { it in 'a'..'z' } > 80 }
        ) "en" else book.language
        val voice = availableVoices.firstOrNull { it.id == s.narratorVoiceId }
            ?: VoiceCasting.narrator(language, availableVoices, engine.defaultVoiceId)
        engine.narratorVoiceId = voice?.id
        return voice != null
    }

    // --------------------------------------------------------------- settings

    private fun applyEngineSettings(s: TtsSettings) {
        engine.baseSpeed = s.speed
        engine.pitchBias = s.pitchBias
    }

    /** ACTION_UPDATE_SETTINGS — apply live, without restarting the book (task A). */
    private fun applySettings(newSettings: TtsSettings) {
        val oldSettings = currentSettings
        if (isRunning && oldSettings.playRecording != newSettings.playRecording &&
            (recording != null || usesRecording(chapterOf(currentPlaybackOffset().toInt()), newSettings))) {
            restartSource(currentPlaybackOffset(), newSettings)
            return
        }
        val oldMaxRoles = currentSettings.maxRoles
        currentSettings = newSettings
        applyEngineSettings(newSettings)
        recording?.let { player ->
            if (!isPaused && newSettings.speed != oldSettings.speed) player.changeSpeed(newSettings.speed)
            syncRecordingCue(player, force = true)
            return
        }
        if (isRunning) selectNarrator(newSettings)
        if (isRunning && newSettings.maxRoles != oldMaxRoles) {
            val snapshot = tracker.snapshot()
            tracker = RoleTracker(maxRoles = newSettings.maxRoles)
            tracker.restore(snapshot)
            lastRoleCount = tracker.roleCount
        }
        if (isRunning && newSettings.rolePlayEnabled && !oldSettings.rolePlayEnabled) {
            tracker.prepareScene(text, currentPlaybackOffset().toInt())
            refreshRoleVoicesIfChanged()
        }
        setRoleVoices(resolvedRoleVoices(newSettings))
        val recast = oldSettings.narratorVoiceId != newSettings.narratorVoiceId ||
            oldSettings.roleVoiceIds != newSettings.roleVoiceIds ||
            oldSettings.autoGenderVoice != newSettings.autoGenderVoice ||
            oldSettings.maxRoles != newSettings.maxRoles
        if (isRunning && (oldSettings.rolePlayEnabled != newSettings.rolePlayEnabled ||
                oldSettings.dramaMode != newSettings.dramaMode || oldSettings.playRecording != newSettings.playRecording ||
                (newSettings.dramaMode && recast))) {
            // The queue contains role and emotion analysis performed under the
            // old mode.  Rebuild only future text from the audible cursor;
            // preserve pause state and discard all old engine callbacks.
            rebuildFutureFromPlaybackCursor()
        } else {
            updateStatus(cursorUtterance)
        }
    }

    private fun resolvedRoleVoices(s: TtsSettings): Map<String, String> {
        if (!s.autoGenderVoice || availableVoices.isEmpty()) return s.roleVoiceIds
        val unassigned = tracker.badges.filter { it.roleKey !in s.roleVoiceIds }
        if (unassigned.isEmpty()) return s.roleVoiceIds
        val narrator = availableVoices.find { it.id == engine.narratorVoiceId }
            ?: return s.roleVoiceIds
        automaticVoices = VoiceCasting.assign(
            unassigned, narrator, availableVoices, s.roleVoiceIds.values.toSet(), automaticVoices,
        )
        return s.roleVoiceIds + automaticVoices
    }

    private fun setRoleVoices(map: Map<String, String>) {
        engine.roleVoiceIds = map
        val narratorId = engine.narratorVoiceId ?: engine.defaultVoiceId
        val roleIds = tracker.badges.associate { badge ->
            badge.roleKey to (map[badge.roleKey]?.takeIf { id -> availableVoices.any { it.id == id } } ?: narratorId)
        }
        val counts = roleIds.values.groupingBy { it }.eachCount()
        sharedVoiceRoles = roleIds.filterValues { it == narratorId || counts.getValue(it) > 1 }.keys
    }

    // ------------------------------------------------------------ sleep timer

    private fun handleSleepTimerCommand(intent: Intent) {
        val minutes = intent.getIntExtra(TtsCommands.EXTRA_SLEEP_MINUTES, -1)
        when {
            minutes < 0 -> {
                sleepTimer.cancel()
                sleepStopArmed = false
                sleepArmedChapter = -1
            }
            minutes == 0 -> {
                sleepArmedChapter = chapterOf(currentPlaybackOffset().toInt())
                sleepStopArmed = false
                sleepTimer.armChapterEnd()
            }
            else -> {
                sleepArmedChapter = -1
                sleepStopArmed = false
                sleepTimer.armMinutes(minutes)
            }
        }
        updateStatus(null)
    }

    private fun chapterOf(start: Int): Int = parsedBook?.chapterAt(start.toLong()) ?: 0

    // --------------------------------------------------------------- status

    private fun updateStatus(u: Utterance?) {
        val prev = TtsStatusHolder.state.value
        val playing = isRunning && !isPaused && !stopRequested
        val status = if (u != null) {
            TtsStatus(
                isPlaying = playing,
                isPaused = isPaused,
                isFinished = false,
                bookId = bookId,
                title = title,
                currentText = u.text,
                chapterIndex = chapterOf(u.start),
                chapterCount = chapterCount,
                offset = u.start.toLong(),
                offsetEnd = u.end.toLong(),
                positionInBook = if (textLength > 0) u.start.toFloat() / textLength else 0f,
                speaker = u.speaker?.let { if (u.inferredSpeaker) "$it（推测）" else it }.orEmpty(),
                emotion = if (currentSettings.emotionEnabled) u.emotion.emotion.displayName else "",
                track = recording?.position,
                trackUnavailable = currentSettings.playRecording && chapterOf(u.start) in failedRecordings,
                narratorVoice = engine.narratorVoiceId,
                roleVoices = engine.roleVoiceIds,
                roles = tracker.badges,
                sleepRemainingSec = sleepTimer.remainingSec,
                sleepAtChapterEnd = sleepTimer.atChapterEnd,
                sleepPresetMinutes = sleepTimer.presetMinutes,
            )
        } else {
            (prev ?: TtsStatus(bookId = bookId, title = title)).copy(
                isPlaying = playing,
                preparing = false,
                isPaused = isPaused,
                isFinished = false,
                bookId = bookId,
                title = title,
                chapterCount = chapterCount,
                narratorVoice = engine.narratorVoiceId,
                roleVoices = engine.roleVoiceIds,
                roles = tracker.badges,
                sleepRemainingSec = sleepTimer.remainingSec,
                sleepAtChapterEnd = sleepTimer.atChapterEnd,
                sleepPresetMinutes = sleepTimer.presetMinutes,
            )
        }
        TtsStatusHolder.update(status)
        if (u != null && u.end > u.start) saveProgress()
        updateNotification(status)
        updateMediaSession(status)
    }

    // ---------------------------------------------------------- persistence

    private fun saveProgress(flush: Boolean = false) {
        val id = bookId ?: return
        // Persist what was actually heard, not the read-ahead offset — the
        // pipeline keeps `offset` a paragraph or two ahead of playback.
        val pos = currentPlaybackOffset()
        val chapterIndex = chapterOf(pos.toInt())
        val progress = ReadingProgress(id, chapterIndex, pos, System.currentTimeMillis())
        scope.launch {
            if (flush) {
                // The service can be destroyed immediately after stopSelf().
                withContext(NonCancellable) {
                    progressStore.save(progress)
                    progressStore.flush()
                }
            } else progressStore.save(progress)
        }
    }

    // ----------------------------------------------------------- media session

    private fun setupMediaSession() {
        mediaSession = MediaSessionCompat(this, "FullReaderTTS").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() { resume() }
                override fun onPause() { pause() }
                override fun onStop() { stopReading() }
                // Hardware / Bluetooth "next-track" reads more naturally as
                // "next chapter" for an audiobook-style session than as
                // "next sentence" (that's what the notification buttons do).
                override fun onSkipToNext() { nextChapterCmd() }
                override fun onSkipToPrevious() { prevChapterCmd() }
                override fun onSeekTo(pos: Long) {
                    if (recording != null) seekRecording(pos.toInt()) else seekTo(pos)
                }
            })
            val mbrIntent = Intent(Intent.ACTION_MEDIA_BUTTON)
                .setClass(this@TtsReadingService, TtsReadingService::class.java)
            setMediaButtonReceiver(
                PendingIntent.getService(
                    this@TtsReadingService, 0, mbrIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            )
            setPlaybackState(
                PlaybackStateCompat.Builder()
                    .setActions(MEDIA_SESSION_ACTIONS)
                    .setState(PlaybackStateCompat.STATE_NONE, 0, 0f)
                    .build()
            )
        }
    }

    private fun updateMediaSession(status: TtsStatus) {
        runCatching {
            val state = when {
                status.isPaused -> PlaybackStateCompat.STATE_PAUSED
                status.isPlaying -> PlaybackStateCompat.STATE_PLAYING
                else -> PlaybackStateCompat.STATE_STOPPED
            }
            val speed = if (status.isPlaying) engine.baseSpeed else 0f
            mediaSession.setPlaybackState(
                PlaybackStateCompat.Builder()
                    .setActions(MEDIA_SESSION_ACTIONS)
                    .setState(state, status.track?.elapsedMs?.toLong() ?: status.offset, speed)
                    .build()
            )
            mediaSession.setMetadata(
                MediaMetadataCompat.Builder()
                    .putString(MediaMetadataCompat.METADATA_KEY_TITLE, status.title)
                    .putString(
                        MediaMetadataCompat.METADATA_KEY_ARTIST,
                        parsedBook?.chapters?.getOrNull(status.chapterIndex)?.title.orEmpty(),
                    )
                    .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, status.track?.durationMs?.toLong() ?: textLength.toLong())
                    .build()
            )
            mediaSession.isActive = status.isPlaying || status.isPaused
        }
    }

    // ----------------------------------------------------------- audio focus

    private fun requestAudioFocus() {
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        runCatching {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(attrs)
                .setWillPauseWhenDucked(true)
                .setOnAudioFocusChangeListener(audioFocusListener)
                .build()
            audioFocusRequest = request
            am.requestAudioFocus(request)
        }
    }

    private fun releaseAudioFocus() {
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audioFocusRequest?.let { req -> runCatching { am.abandonAudioFocusRequest(req) } }
        audioFocusRequest = null
    }

    private fun registerNoisyReceiver() {
        if (noisyReceiverRegistered) return
        runCatching {
            ContextCompat.registerReceiver(
                this, noisyReceiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            noisyReceiverRegistered = true
        }
    }

    private fun unregisterNoisyReceiver() {
        if (!noisyReceiverRegistered) return
        runCatching { unregisterReceiver(noisyReceiver) }
        noisyReceiverRegistered = false
    }

    // --------------------------------------------------------- foreground

    private fun startForegroundCompat() {
        val notification = buildNotification(TtsStatus(title = title))
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(
                NOTIFICATION_ID, notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun stopForegroundCompat() {
        // minSdk is 26; the pre-24 boolean overload is unreachable.
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "听书", NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
            }
        )
    }

    private fun updateNotification(status: TtsStatus) {
        runCatching {
            getSystemService(NotificationManager::class.java)
                .notify(NOTIFICATION_ID, buildNotification(status))
        }
    }

    private fun buildNotification(status: TtsStatus): Notification {
        val openPi = PendingIntent.getActivity(
            this, 100, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val prevPi = PendingIntent.getService(
            this, 101, TtsCommands.serviceIntent(this, TtsCommands.ACTION_SKIP_BACK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val playPausePi = PendingIntent.getService(
            this, 102, TtsCommands.serviceIntent(this, TtsCommands.ACTION_TOGGLE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val nextPi = PendingIntent.getService(
            this, 103, TtsCommands.serviceIntent(this, TtsCommands.ACTION_SKIP_FORWARD),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopPi = PendingIntent.getService(
            this, 104, TtsCommands.serviceIntent(this, TtsCommands.ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val text = status.currentText.ifBlank { "正在朗读…" }

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_play)
            .setContentTitle(status.title.ifBlank { "听书" })
            .setContentText(text)
            .setContentIntent(openPi)
            .setOngoing(status.isPlaying)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .addAction(R.drawable.ic_stat_skip_prev, "上一段", prevPi)
            .addAction(
                if (status.isPaused) R.drawable.ic_stat_play else R.drawable.ic_stat_pause,
                if (status.isPaused) "继续" else "暂停",
                playPausePi,
            )
            .addAction(R.drawable.ic_stat_skip_next, "下一句", nextPi)
            .addAction(R.drawable.ic_stat_stop, "停止", stopPi)
            .setStyle(
                MediaNotificationCompat.MediaStyle()
                    .setMediaSession(mediaSession.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
        if (status.speaker.isNotBlank()) builder.setSubText(status.speaker)
        return builder.build()
    }

    companion object {
        private const val TAG = "TtsReadingService"
        private const val CHANNEL_ID = "tts_reading"
        private const val NOTIFICATION_ID = 401

        /** How many utterances (spoken + silence) may be queued in the engine at once. */
        private const val PIPELINE_DEPTH = 4

        /** Sleep-timer fade-out window, in seconds, before a minutes-based stop. */
        private const val FADE_WINDOW_SEC = 5

        private const val HISTORY_LIMIT = 48
        private val GENERIC_CHAPTER_TITLES = setOf("正文", "内容", "正文内容", "开始阅读")

        private val MEDIA_SESSION_ACTIONS: Long =
            PlaybackStateCompat.ACTION_PLAY_PAUSE or
                PlaybackStateCompat.ACTION_PLAY or
                PlaybackStateCompat.ACTION_PAUSE or
                PlaybackStateCompat.ACTION_STOP or
                PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
                PlaybackStateCompat.ACTION_SEEK_TO
    }
}
