package com.fullreader.app.tts

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.fullreader.app.MainActivity
import com.fullreader.app.R
import com.fullreader.app.data.AppContainer
import com.fullreader.app.data.books.ProgressStore
import com.fullreader.app.data.books.ReadingProgress
import com.fullreader.app.data.text.BookTextCache
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Foreground service that reads the current book aloud.
 *
 * The reading loop lives on the main dispatcher and drives [TtsEngine] one
 * utterance at a time: paragraph → [DialogueSplitter] → [RoleTracker] →
 * [SentenceSplitter] → [EmotionAnalyzer] → speak → await onDone → next.
 * Pause / resume / skip / stop are expressed as intent commands.
 */
class TtsReadingService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var container: AppContainer
    private lateinit var engine: TtsEngine
    private lateinit var progressStore: ProgressStore
    private lateinit var wakeLock: PowerManager.WakeLock

    private var bookId: String? = null
    private var title = ""
    private var text = ""
    private var textLength = 0
    private var chapterCount = 0
    private var parsedBook: com.fullreader.app.data.format.ParsedBook? = null

    private val tracker = RoleTracker(maxRoles = 4)
    private val pending = ArrayDeque<Utterance>()
    private var paragraphStart = 0
    private var offset = 0L
    private var seq = 0

    private var currentUtterance: Utterance? = null
    private var speechDone = CompletableDeferred<String?>(null)

    private var isRunning = false
    private var isPaused = false
    private var stopRequested = false

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        progressStore = ProgressStore(this)
        engine = TtsEngine(this)
        engine.onUtteranceDone = { id -> onSpeechEnded(id) }
        engine.onUtteranceError = { id -> onSpeechEnded(id) }
        wakeLock = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "FullReader:TTS")
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            TtsCommands.ACTION_START -> {
                bookId = intent.getStringExtra(TtsCommands.EXTRA_BOOK_ID)
                title = intent.getStringExtra(TtsCommands.EXTRA_TITLE) ?: ""
                offset = intent.getLongExtra(TtsCommands.EXTRA_START_OFFSET, 0L)
                engine.baseSpeed = intent.getFloatExtra(TtsCommands.EXTRA_SPEED, 1.0f)
                engine.pitchBias = intent.getFloatExtra(TtsCommands.EXTRA_PITCH, 1.0f)
                engine.emotionEnabled = intent.getBooleanExtra(TtsCommands.EXTRA_EMOTION, true)
                engine.narratorVoiceId = intent.getStringExtra(TtsCommands.EXTRA_NARRATOR_VOICE)
                @Suppress("UNCHECKED_CAST")
                val roles = (intent.getSerializableExtra(TtsCommands.EXTRA_ROLE_VOICES)
                    as? HashMap<String, String>)?.toMap().orEmpty()
                engine.roleVoiceIds = roles
                startForegroundCompat()
                if (!engine.ready) {
                    engine.onReady = { ok ->
                        if (ok) scope.launch { startReading() } else failStart("语音引擎初始化失败")
                    }
                    engine.init()
                } else {
                    scope.launch { startReading() }
                }
            }
            TtsCommands.ACTION_PAUSE -> pause()
            TtsCommands.ACTION_RESUME -> resume()
            TtsCommands.ACTION_STOP -> stopReading()
            TtsCommands.ACTION_SKIP_FORWARD -> skipForward()
            TtsCommands.ACTION_SKIP_BACK -> skipBack()
        }
        return START_NOT_STICKY
    }

    // ------------------------------------------------------------------ loop

    private suspend fun startReading() {
        if (isRunning) return
        isRunning = true
        stopRequested = false
        isPaused = false
        seq = 0
        pending.clear()

        val id = bookId
        val book = id?.let { container.bookRepository.getBook(it) }
        if (book == null) { failStart("找不到这本书"); return }
        val parsed = BookTextCache.load(book, container.bookRepository)
        if (parsed == null) { failStart("无法解析书籍内容"); return }

        text = parsed.text
        textLength = text.length
        chapterCount = parsed.chapters.size
        parsedBook = parsed
        if (offset >= textLength) offset = 0L
        paragraphStart = offset.toInt()

        requestAudioFocus()

        var loopGuard = 0
        while (!stopRequested) {
            if (isPaused) {
                updateStatus(null)
                delay(300)
                continue
            }
            if (pending.isEmpty()) {
                // Reading can run far longer than a one-shot wakelock; top it up
                // each paragraph so the CPU stays awake across a long session.
                if (!wakeLock.isHeld) wakeLock.acquire(60 * 60 * 1000L)
                val result = AloudBuilder.buildParagraph(text, offset.toInt(), tracker, seq)
                seq += result.utterances.size
                pending.addAll(result.utterances)
                paragraphStart = result.startOffset
                offset = result.endOffset.toLong()
                if (result.utterances.isEmpty()) {
                    if (offset >= textLength) break
                    // Consecutive newlines / whitespace — guard against a stuck loop.
                    if (++loopGuard > 5000) break
                    continue
                }
                loopGuard = 0
            }
            val u = pending.removeFirst()
            currentUtterance = u
            updateStatus(u)
            if (!awaitSpeech(u)) {
                // Interrupted by pause / skip / stop — loop re-evaluates flags.
                if (stopRequested) break
            }
        }

        if (!stopRequested) {
            TtsStatusHolder.update(TtsStatusHolder.state.value?.copy(
                isPlaying = false, isPaused = false, isFinished = true
            ) ?: TtsStatus(isFinished = true))
        }
        saveProgress()
        releaseAudioFocus()
        if (wakeLock.isHeld) wakeLock.release()
        isRunning = false
        stopForegroundCompat()
        stopSelf()
    }

    /** Await the engine's onDone/onError for [u]. Returns false if interrupted. */
    private suspend fun awaitSpeech(u: Utterance): Boolean {
        val id = "utt-${u.index}"
        speechDone = CompletableDeferred()
        engine.speak(u.text, id, u.role, u.emotion)
        // A slow 200-char sentence at low speed can take ~40s; give it headroom.
        val result = withTimeoutOrNull(60_000) { speechDone.await() }
        return result != null
    }

    private fun onSpeechEnded(id: String) {
        if (!speechDone.isCompleted) speechDone.complete(id)
    }

    // ------------------------------------------------------------- commands

    private fun pause() {
        if (!isRunning) return
        isPaused = true
        engine.stop()
        if (!speechDone.isCompleted) speechDone.complete(null)
        currentUtterance?.let { pending.addFirst(it) }   // re-speak on resume
        updateStatus(null)
    }

    private fun resume() {
        if (!isRunning) return
        isPaused = false
    }

    private fun skipForward() {
        if (!isRunning) return
        engine.stop()
        if (!speechDone.isCompleted) speechDone.complete(null)
        updateStatus(null)
    }

    private fun skipBack() {
        if (!isRunning) return
        engine.stop()
        if (!speechDone.isCompleted) speechDone.complete(null)
        pending.clear()
        offset = paragraphStart.toLong()
        updateStatus(null)
    }

    private fun stopReading() {
        stopRequested = true
        isPaused = false
        engine.stop()
        if (!speechDone.isCompleted) speechDone.complete(null)
        TtsStatusHolder.clear()
        saveProgress()
        if (wakeLock.isHeld) wakeLock.release()
        releaseAudioFocus()
        stopForegroundCompat()
        stopSelf()
    }

    private fun failStart(message: String) {
        TtsStatusHolder.update(TtsStatusHolder.state.value?.copy(
            isPlaying = false, error = message
        ) ?: TtsStatus(error = message))
        stopForegroundCompat()
        stopSelf()
    }

    // --------------------------------------------------------------- status

    private fun updateStatus(u: Utterance?) {
        val status = TtsStatus(
            isPlaying = isRunning && !isPaused && !stopRequested,
            isPaused = isPaused,
            isFinished = false,
            bookId = bookId,
            title = title,
            currentText = u?.text.orEmpty(),
            chapterIndex = chapterOf(u?.start ?: 0),
            chapterCount = chapterCount,
            offset = (u?.start ?: 0).toLong(),
            positionInBook = if (textLength > 0) (u?.start?.toFloat() ?: 0f) / textLength else 0f,
        )
        TtsStatusHolder.update(status)
        updateNotification(status)
    }

    private fun chapterOf(start: Int): Int =
        parsedBook?.chapterAt(start.toLong()) ?: 0

    // ---------------------------------------------------------- persistence

    private fun saveProgress() {
        val id = bookId ?: return
        val chapterIndex = chapterOf(currentUtterance?.start ?: paragraphStart)
        val progress = ReadingProgress(id, chapterIndex, offset, System.currentTimeMillis())
        scope.launch {
            runCatching { progressStore.save(progress) }
        }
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
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else @Suppress("DEPRECATION") stopForeground(true)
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
        val pausePi = PendingIntent.getService(
            this, 101, TtsCommands.serviceIntent(this, TtsCommands.ACTION_PAUSE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val resumePi = PendingIntent.getService(
            this, 102, TtsCommands.serviceIntent(this, TtsCommands.ACTION_RESUME),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopPi = PendingIntent.getService(
            this, 103, TtsCommands.serviceIntent(this, TtsCommands.ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val nextPi = PendingIntent.getService(
            this, 104, TtsCommands.serviceIntent(this, TtsCommands.ACTION_SKIP_FORWARD),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val prevPi = PendingIntent.getService(
            this, 105, TtsCommands.serviceIntent(this, TtsCommands.ACTION_SKIP_BACK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val text = status.currentText.ifBlank { "正在朗读…" }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_play)
            .setContentTitle(status.title.ifBlank { "听书" })
            .setContentText(text)
            .setContentIntent(openPi)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .addAction(R.drawable.ic_stat_skip_prev, "上一句", prevPi)
            .addAction(
                if (status.isPaused) R.drawable.ic_stat_play else R.drawable.ic_stat_pause,
                if (status.isPaused) "继续" else "暂停",
                if (status.isPaused) resumePi else pausePi,
            )
            .addAction(R.drawable.ic_stat_skip_next, "下一句", nextPi)
            .addAction(R.drawable.ic_stat_stop, "停止", stopPi)
            .build()
    }

    private fun requestAudioFocus() {
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        runCatching {
            am.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
        }
    }

    private fun releaseAudioFocus() {
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        runCatching { am.abandonAudioFocus(null) }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        engine.onUtteranceDone = null
        engine.onUtteranceError = null
        engine.shutdown()
        if (wakeLock.isHeld) wakeLock.release()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "tts_reading"
        private const val NOTIFICATION_ID = 401
    }
}
