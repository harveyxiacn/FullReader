package com.fullreader.app.tts

import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Sleep-timer bookkeeping for [TtsReadingService], split out so the service
 * doesn't have to interleave countdown plumbing with the reading loop.
 *
 * Ticks against [SystemClock.elapsedRealtime] — never a wall-clock
 * timestamp, which can jump on timezone changes, NTP sync or the user
 * editing the clock, all of which would corrupt a countdown mid-flight.
 *
 * Two modes:
 *  - "N minutes": [armMinutes] starts a countdown; [onExpire] fires once it
 *    reaches zero.
 *  - "end of current chapter": [armChapterEnd] just flips [atChapterEnd] —
 *    there is no time to count down, so the service itself is responsible
 *    for noticing a chapter-boundary crossing and stopping.
 */
class SleepTimer(private val scope: CoroutineScope) {

    private var job: Job? = null
    private var deadlineRealtime: Long = -1L

    /** True once armed for "stop at the end of the current chapter". */
    var atChapterEnd: Boolean = false
        private set

    /** Seconds left on a minutes-based countdown; -1 when not counting down. */
    var remainingSec: Int = -1
        private set

    /** The selected chip stays highlighted while its countdown changes. */
    var presetMinutes: Int = -1
        private set

    /** True when either timer mode is armed. */
    val isArmed: Boolean get() = atChapterEnd || deadlineRealtime > 0

    /** Fires on the caller's dispatcher when a minutes-based timer reaches zero. */
    var onExpire: (() -> Unit)? = null

    /** Fires roughly once a second while a minutes-based timer is running. */
    var onTick: (() -> Unit)? = null

    /** Cancel any armed timer (both modes). */
    fun cancel() {
        job?.cancel()
        job = null
        deadlineRealtime = -1L
        remainingSec = -1
        atChapterEnd = false
        presetMinutes = -1
    }

    /** Arm "stop when the current chapter ends" — no countdown involved. */
    fun armChapterEnd() {
        job?.cancel()
        job = null
        deadlineRealtime = -1L
        remainingSec = -1
        atChapterEnd = true
        presetMinutes = 0
    }

    /** Arm a plain N-minute countdown. */
    fun armMinutes(minutes: Int) {
        job?.cancel()
        atChapterEnd = false
        presetMinutes = minutes
        val ms = (minutes.coerceAtLeast(0) * 60_000L)
        deadlineRealtime = SystemClock.elapsedRealtime() + ms
        job = scope.launch {
            while (isActive) {
                val left = deadlineRealtime - SystemClock.elapsedRealtime()
                remainingSec = (left / 1000L).toInt().coerceAtLeast(0)
                if (left <= 0) {
                    remainingSec = 0
                    onTick?.invoke()
                    onExpire?.invoke()
                    break
                }
                onTick?.invoke()
                delay(1_000L)
            }
        }
    }
}
