package com.fullreader.app.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class PlaybackSourceTest {
    @Test fun localTrackDoesNotRequireAnInstalledSystemVoice() {
        val state = TtsStatus(title = "雾里的歌声", error = "没有可用音色", systemSpeechError = true)
        val local = state.forPlaybackSource(recorded = true)
        assertNull(local.error)
        assertEquals(state.title, local.title)
        assertSame(state, state.forPlaybackSource(recorded = false))
        assertEquals("没有可用音色", state.error)
    }

    @Test fun bookAndDamagedTrackErrorsStayVisible() {
        val missing = TtsStatus(error = "找不到这本书")
        val damaged = TtsStatus(error = "演绎音轨不可用", trackUnavailable = true, systemSpeechError = true)
        assertSame(missing, missing.forPlaybackSource(recorded = true))
        assertSame(damaged, damaged.forPlaybackSource(recorded = true))
    }

    @Test fun unavailableSpeechHandsOffTheFailedChapterExactlyOnce() {
        val failure = TtsStatus(
            bookId = "fixture", chapterIndex = 1, chapterCount = 3, chapterStopped = true,
            offset = 45L, error = "没有离线音色", systemSpeechError = true,
        )
        try {
            TtsStatusHolder.update(failure)
            TtsStatusHolder.consumeChapterStop(failure)
            val retained = failure.copy(chapterStopped = false)
            assertEquals(retained, TtsStatusHolder.state.value)
            TtsStatusHolder.consumeChapterStop(failure)
            assertEquals(retained, TtsStatusHolder.state.value)
            val resumed = TtsStatus(isPlaying = true, chapterIndex = 2)
            TtsStatusHolder.update(resumed)
            TtsStatusHolder.consumeChapterStop(failure)
            assertSame(resumed, TtsStatusHolder.state.value)
            val timer = failure.copy(error = null, systemSpeechError = false)
            TtsStatusHolder.update(timer)
            TtsStatusHolder.consumeChapterStop(timer)
            assertNull(TtsStatusHolder.state.value)
        } finally {
            TtsStatusHolder.clear()
        }
    }

    @Test fun nextRecordingIsAnExplicitForwardOnlyRecoveryForMissingSpeech() {
        val failure = TtsStatus(chapterIndex = 1, chapterCount = 6, error = "缺少音色", systemSpeechError = true)
        assertEquals(2, failure.nextRecordedChapter(setOf(0, 5, 2)))
        assertNull(failure.nextRecordedChapter(setOf(0, 6)))
        assertNull(failure.nextRecordedChapter(setOf(0, 1, 2)))
        assertNull(failure.copy(error = null).nextRecordedChapter(setOf(2)))
        assertNull(failure.copy(systemSpeechError = false).nextRecordedChapter(setOf(2)))
    }

    @Test fun followingTheFailureThenTurningThePageDoesNotShowAStaleRecoveryAction() {
        val pending = TtsStatus(chapterIndex = 1, chapterCount = 3, chapterStopped = true,
            error = "第 2 章没有语音", systemSpeechError = true)
        assertSame(pending, pending.forPlaybackSource(recorded = true, visibleChapter = 0))
        val followed = pending.copy(chapterStopped = false)
        assertSame(followed, followed.forPlaybackSource(recorded = false, visibleChapter = 1))
        assertSame(followed, followed.forPlaybackSource(true, visibleChapter = 0, autoFollow = false))
        val moved = followed.forPlaybackSource(recorded = true, visibleChapter = 2)
        assertNull(moved.error)
        assertNull(moved.nextRecordedChapter(setOf(0, 2)))
    }
}
