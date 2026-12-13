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
}
