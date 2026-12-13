package com.fullreader.app.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceCastingTest {

    private fun v(id: String, locale: String, gender: String = "", quality: String = "normal", net: Boolean = false) =
        TtsVoice(id, id, locale, gender, quality, net)

    private fun b(key: String, gender: Gender) = RoleBadge(key, "名$key", gender)

    private val narrator = v("nar", "zh-CN", "male")

    @Test fun theSampleRespectsCustomChoicesAndMissingVoices() {
        val cast = listOf(RoleBadge("R1", "林晚"), RoleBadge("R0", "陆川"))
        val suggested = VoiceCasting.rainSceneCast(cast)
        val lin = v("cmn-cn-x-ssa-local", "zh-CN")
        val lu = v("cmn-cn-x-cce-local", "zh-CN")
        val voices = listOf(narrator, v("alternate", "zh-CN"), lin, lu)
        assertEquals(mapOf("R1" to lin.id, "R0" to lu.id),
            VoiceCasting.assign(cast, narrator, voices, emptySet(), suggested))
        val fallback = VoiceCasting.assign(cast, narrator, voices - lu, setOf(lin.id), suggested)
        assertTrue(fallback.values.all { it == "alternate" || it == narrator.id })
    }

    @Test fun labelsAreReadableAndKeepTheEngineId() {
        val raw = listOf(v("cmn-cn-x-ccc-local", "zh-CN"), v("cmn-cn-x-ccd-local", "cmn-CN"),
            v("cmn-cn-x-ccc-network", "zh-CN", net = true), v("Alice", "en-US"))
        val voices = VoiceCasting.labelVoices(raw)
        assertEquals(raw.map { it.id }, voices.map { it.id })
        assertEquals(listOf("音色 1", "音色 2", "音色 1", "Alice"), voices.map { it.name })
        assertEquals("普通话 · 音色 2 · 离线", voices[1].displayLabel)
        assertEquals("普通话 · 音色 1 · 联网", voices[2].displayLabel)
    }

    @Test fun aNewSpeakerDoesNotTakeAnEstablishedVoice() {
        val available = listOf(narrator, v("a", "zh-CN"), v("b", "zh-CN"))
        val cast = listOf(b("R0", Gender.UNKNOWN), b("R1", Gender.FEMALE))
        val previous = mapOf("R0" to "a")
        val result = VoiceCasting.assign(cast, narrator, available, emptySet(), previous)
        assertEquals(mapOf("R0" to "a", "R1" to "b"), result)
        val reserved = VoiceCasting.assign(cast, narrator, available, setOf("a"), previous)
        assertFalse("a" in reserved.values)
    }

    @Test fun `a Chinese book on an English device uses an installed Mandarin narrator`() {
        val english = v("system", "en-US")
        val cantonese = v("hk", "yue-HK")
        val cloud = v("online", "zh-CN", net = true)
        assertEquals(narrator, VoiceCasting.narrator("zh-Hans-CN", listOf(english, cantonese, cloud, narrator), english.id))
        assertEquals(null, VoiceCasting.narrator("zh-CN", listOf(english, cloud), english.id))
    }

    @Test fun `supports recognises zh variants and rejects junk`() {
        listOf("zh-CN", "zh-Hans-CN", "zh_HK", "zh-TW", "cmn", "yue", "zh_CN_#Hans", "en-US")
            .forEach { assertTrue(it, VoiceCasting.supports(it)) }
        listOf("", "  ", "#", "123", "x").forEach { assertFalse(it, VoiceCasting.supports(it)) }
    }

    @Test fun `mandarin narrator only casts mandarin voices with gender and offline preference`() {
        val avail = listOf(
            narrator,
            v("cn-f-net", "zh-Hans-CN", "female", "very_high", net = true),
            v("cn-f-off", "zh-CN", "female"),
            v("cn-m-off", "cmn", "male"),
            v("hk-f", "zh-HK", "female"),
            v("en-f", "en-US", "female"),
        )
        val r = VoiceCasting.assign(listOf(b("R0", Gender.FEMALE), b("R1", Gender.MALE)), narrator, avail, emptySet())
        assertEquals(mapOf("R0" to "cn-f-off", "R1" to "cn-m-off"), r)
    }

    @Test fun `cantonese narrator stays in cantonese`() {
        val nar = v("nar-hk", "zh-HK", "male")
        val avail = listOf(v("yue-f", "yue-HK", "female"), v("mo-m", "zh-MO", "male"), v("cn-f", "zh-CN", "female"))
        val r = VoiceCasting.assign(listOf(b("R0", Gender.FEMALE), b("R1", Gender.MALE)), nar, avail, emptySet())
        assertEquals(mapOf("R0" to "yue-f", "R1" to "mo-m"), r)
    }

    @Test fun `english narrator ignores chinese voices`() {
        val nar = v("en-nar", "en-US", "male")
        val avail = listOf(v("en-f", "en-GB", "female"), v("cn-f", "zh-CN", "female"))
        assertEquals(mapOf("R0" to "en-f"), VoiceCasting.assign(listOf(b("R0", Gender.FEMALE)), nar, avail, emptySet()))
    }

    @Test fun `runs out of voices then reuses narrator and never its own id as independent`() {
        val avail = listOf(narrator, v("cn-m-off", "zh-CN", "male"))
        val r = VoiceCasting.assign(listOf(b("R0", Gender.MALE), b("R1", Gender.MALE)), narrator, avail, emptySet())
        assertEquals(mapOf("R0" to "cn-m-off", "R1" to "nar"), r)
    }

    @Test fun `female role falls back to narrator when only same-voice or none left and narrator is female`() {
        val nf = v("nf", "zh-CN", "female")
        val r = VoiceCasting.assign(listOf(b("R0", Gender.FEMALE)), nf, listOf(v("cn-m", "zh-CN", "male")), emptySet())
        assertEquals(mapOf("R0" to "nf"), r)
    }

    @Test fun `reserved voices are avoided`() {
        val avail = listOf(v("cn-f-a", "zh-CN", "female"), v("cn-f-b", "zh-CN", "female"))
        assertEquals(
            mapOf("R0" to "cn-f-b"),
            VoiceCasting.assign(listOf(b("R0", Gender.FEMALE)), narrator, avail, setOf("cn-f-a")),
        )
        assertEquals(
            mapOf("R0" to "nar"),
            VoiceCasting.assign(listOf(b("R0", Gender.FEMALE)), narrator, avail, setOf("cn-f-a", "cn-f-b")),
        )
    }

    @Test fun `known-gender roles are cast before unknown ones`() {
        val avail = listOf(v("cn-f-off", "zh-CN", "female"), v("cn-m-off", "zh-CN", "male"))
        val r = VoiceCasting.assign(listOf(b("R0", Gender.UNKNOWN), b("R1", Gender.FEMALE)), narrator, avail, emptySet())
        assertEquals(mapOf("R0" to "cn-m-off", "R1" to "cn-f-off"), r)
    }

    @Test fun `result does not depend on input order`() {
        val avail = listOf(
            v("a", "zh-CN", "female"), v("b", "zh-CN", "female", "high"),
            v("c", "zh-CN", "male"), v("d", "zh-CN", "", net = true),
        )
        val badges = listOf(b("R0", Gender.FEMALE), b("R1", Gender.MALE), b("R2", Gender.UNKNOWN), b("R10", Gender.FEMALE))
        assertEquals(
            VoiceCasting.assign(badges, narrator, avail, emptySet()),
            VoiceCasting.assign(badges.reversed(), narrator, avail.reversed(), emptySet()),
        )
    }
}
