package com.fullreader.app.tts.studio

import com.fullreader.app.data.format.TxtParser
import com.fullreader.app.tts.Emotion
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File

class StudioTest {
    private val sample = File("src/main/assets/rain_scene.txt")
    private val book = sample.inputStream().use { TxtParser.parse(it, "sample.txt") }
    private val script get() = StudioScript.export(book, 0)
    private val audio = "recording".repeat(24)

    private fun pack(change: (JSONObject) -> Unit = {}): ByteArray {
        val index = script
        val lines = index.getJSONArray("cues")
        repeat(lines.length()) { i ->
            lines.getJSONObject(i).apply {
                put("atMs", i * 1000)
                remove("text")
                remove("source")
                remove("instruction")
            }
        }
        index.put("format", VoicePack.FORMAT)
            .put("durationMs", lines.length() * 1000)
            .put("audioBytes", audio.length)
            .put("audioSha256", VoicePack.sha256(audio))
        change(index)
        val header = index.toString().toByteArray()
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use {
            it.writeBytes("FRVOICE1")
            it.writeInt(header.size)
            it.write(header)
            it.writeBytes(audio)
        }
        return bytes.toByteArray()
    }

    private fun parse(bytes: ByteArray) = VoicePack.read(bytes.inputStream(), bytes.size.toLong(), book)
    private fun rejected(bytes: ByteArray) = assertTrue(runCatching { parse(bytes) }.isFailure)

    @Test fun timestampsAndOffsetsUseTheSameCues() {
        val result = parse(pack())
        val lines = result.cues
        assertEquals(0, result.atTime(-1))
        assertEquals(1, result.atTime(1000))
        assertEquals(lines.lastIndex, result.atTime(Int.MAX_VALUE))
        lines.forEachIndexed { i, cue ->
            assertEquals(i, result.atTime(cue.atMs))
            assertEquals(i, result.atOffset(cue.start.toLong()))
            assertEquals(i, result.atOffset(cue.end - 1L))
            assertEquals(minOf(i + 1, lines.lastIndex), result.atOffset(cue.end.toLong()))
            if (i > 0) assertEquals(i - 1, result.atTime(cue.atMs - 1))
        }
        val skipped = result.atOffset(book.text.indexOf("陆川惊呼").toLong())
        assertEquals("陆川", lines[skipped].speaker)
        assertEquals(Emotion.EXCITED, lines[skipped].emotion)
    }

    @Test fun rejectsWrongBookTextWrongChapterAndOffsetDrift() {
        rejected(pack { it.put("chapter", 8) })
        rejected(pack { it.put("chapterSha256", "unknown") })
        rejected(pack { it.put("end", 80) })
        rejected(pack { it.getJSONArray("cues").getJSONObject(3).put("sha256", "stale") })
        rejected(pack { it.getJSONArray("cues").getJSONObject(3).put("start", 1) })
        rejected(pack { it.getJSONArray("cues").getJSONObject(0).put("end", Int.MAX_VALUE) })
    }

    @Test fun rebasesEveryCueWhenOnlyThePrefixChanges() {
        val prefix = "新增题记🐈\n"
        val shifted = book.copy(
            text = prefix + book.text,
            chapters = book.chapters.map { it.copy(charOffset = it.charOffset + prefix.length) },
        )
        val legacy = pack { it.remove("parserVersion") }
        val actual = VoicePack.read(legacy.inputStream(), legacy.size.toLong(), shifted)
        val original = parse(legacy)
        assertEquals(original.cues.map { it.copy(start = it.start + prefix.length, end = it.end + prefix.length) },
            actual.cues)
        assertEquals(original.atTime(8000), actual.atTime(8000))
        assertEquals(4, actual.atOffset(actual.cues[4].start.toLong()))
    }

    @Test fun rebasingIsBoundedAndNeverAcceptsEditedText() {
        assertEquals(StudioScript.PARSER_VERSION, script.getInt("parserVersion"))
        fun move(index: JSONObject, shift: Int) {
            for (key in listOf("start", "end")) {
                index.put(key, index.getInt(key) + shift)
                val lines = index.getJSONArray("cues")
                repeat(lines.length()) { i ->
                    val row = lines.getJSONObject(i)
                    row.put(key, row.getInt(key) + shift)
                }
            }
        }
        val relocated = pack { move(it, Int.MAX_VALUE - it.getInt("end")) }
        assertEquals(parse(pack()).cues, parse(relocated).cues)
        rejected(pack { move(it, -1) })
        rejected(pack { move(it, 40); it.getJSONArray("cues").getJSONObject(0).put("start", 39) })
        val changed = book.copy(text = book.text.replaceFirst("雨", "雪"))
        val error = runCatching { VoicePack.read(relocated.inputStream(), relocated.size.toLong(), changed) }
            .exceptionOrNull()
        assertTrue(error?.message.orEmpty().contains("第 1 章"))
    }

    @Test fun rejectsTruncationTrailingDataAndCorruption() {
        val bytes = pack()
        rejected(bytes.copyOf(8))
        rejected(bytes.copyOf(bytes.size - 12))
        rejected(bytes + 0)
        rejected(bytes.clone().apply { this[lastIndex] = 0 })
        rejected(bytes.clone().apply { this[0] = 0 })
        rejected(bytes.clone().apply { this[8] = 127 })
        rejected(pack { it.put("durationMs", -1) })
        rejected(pack { it.put("audioBytes", Long.MAX_VALUE) })
    }

    @Test fun rejectsInvalidTimingAndUnsupportedLabels() {
        rejected(pack { it.put("chapter", 0x1_0000_0000L) })
        rejected(pack { it.put("durationMs", "30000") })
        rejected(pack { it.getJSONArray("cues").getJSONObject(2).put("atMs", 2190.7) })
        rejected(pack { it.getJSONArray("cues").getJSONObject(0).put("atMs", -1) })
        rejected(pack { it.getJSONArray("cues").getJSONObject(1).put("atMs", 0) })
        rejected(pack { it.getJSONArray("cues").getJSONObject(1).put("emotion", "invalid") })
        rejected(pack { it.getJSONArray("cues").getJSONObject(1).put("speaker", "a\nb") })
        rejected(pack { it.put("durationMs", 500) })
    }

    @Test fun scriptIsScopedToTheSelectedChapterAndPreservesSource() {
        val source = "第一章 春雨\n旧事。\n第二章 夏夜\n林晚轻声说：“好。”\n林晚问道：“听见了吗？”"
        val b = TxtParser.parse(source.byteInputStream(), "story.txt")
        val last = b.chapters.lastIndex
        assertTrue(last > 0)
        val data = StudioScript.export(b, last)
        assertFalse(data.toString().contains("旧事"))
        assertEquals(last, data.getInt("chapter"))
        val lines = data.getJSONArray("cues")
        for (i in 0 until lines.length()) {
            val row = lines.getJSONObject(i)
            val raw = b.text.substring(row.getInt("start"), row.getInt("end"))
            assertEquals(raw, row.getString("source"))
            assertEquals(VoicePack.sha256(raw), row.getString("sha256"))
        }
    }

    @Test fun shortPhrasesStayTogetherForOneNaturalPerformance() {
        val rows = script.getJSONArray("cues")
        val lines = List(rows.length()) { rows.getJSONObject(it) }
        val soft = lines.single { it.getString("source") == "嘘……你吓着它了。" }
        assertEquals("GENTLE", soft.getString("emotion"))
        assertEquals("林晚", soft.getString("speaker"))
        assertEquals(3, lines.map { it.getString("voice") }.distinct().size)
        assertFalse(lines.any { it.getString("source") == "陆川惊呼：" })
    }

    @Test fun bundledTrackMatchesExactlyTheParsedOriginal() {
        val asset = File("src/main/assets/rain_scene.frvoice")
        val result = asset.inputStream().use { VoicePack.read(it, asset.length(), book) }
        assertTrue(result.durationMs in 20_000..120_000)
        assertEquals(setOf("林晚", "陆川"), result.cues.map { it.speaker }.filter(String::isNotBlank).toSet())
        assertEquals(0, result.cues.first().start)
        assertEquals(book.text.trimEnd().length, result.cues.last().end)
        val line = result.cues.single { it.emotion == Emotion.EXCITED }
        assertEquals("它还活着！", book.text.substring(line.start, line.end))
    }

    @Test fun returningActorKeepsVoiceEvenWhenAnotherSpeakerNowAppearsFirst() {
        val raw = "第一章 灯光\n林晚说：“别走。”\n林晚低声道：“等一下。”\n" +
            "第二章 大雨\n陆川问道：“谁？”\n陆川喊道：“等一下！”\n林晚说：“我。”"
        val b = TxtParser.parse(raw.byteInputStream(), "灯火.txt")
        val first = StudioScript.export(b, 0)
        val actors = StudioScript.actorAssignments(first)
        assertEquals("Serena", actors["林晚"])
        val next = StudioScript.export(b, 1, actors = actors)
        val nextActors = StudioScript.actorAssignments(next)
        assertEquals(actors["林晚"], nextActors["林晚"])
        assertEquals("Dylan", nextActors["陆川"])
        fun seed(rows: org.json.JSONArray) = (0 until rows.length())
            .map { rows.getJSONObject(it) }.first { it.getString("speaker") == "林晚" }.getLong("seed")
        assertEquals(seed(first.getJSONArray("cues")), seed(next.getJSONArray("cues")))
    }

    @Test fun oldActorsWhoAreAbsentDoNotReserveEveryVoiceSlot() {
        val cast = (0..3).associate { "未出场$it" to "R$it" }
        val fresh = StudioScript.export(book, 0, cast)
        assertEquals(setOf("陆川", "林晚"), StudioScript.actorAssignments(fresh).keys)
    }

    @Test fun eachNamedOneLinerGetsACastSlotButAnonymousDialogueIsNotGuessed() {
        val b = TxtParser.parse(("雨下了一夜。\n林晚说：“听。”\n陆川问道：“什么？”\n" +
            "她答道：“没事。”").byteInputStream(), "夜雨.txt")
        val old = (0..3).associate { "缺席$it" to "R$it" }
        val output = StudioScript.export(b, 0, cast = old, actors = mapOf("林晚" to "Sohee"))
        val cast = StudioScript.actorAssignments(output)
        assertEquals(setOf("林晚", "陆川"), cast.keys)
        assertEquals("Sohee", cast["林晚"])
        val array = output.getJSONArray("cues")
        val rows = List(array.length()) { array.getJSONObject(it) }
        assertEquals(4, rows.map { it.getString("voice") }.distinct().size)
        val anonymous = rows.single { it.getString("source") == "没事。" }
        assertEquals("", anonymous.getString("speaker"))
        assertTrue(anonymous.getBoolean("dialogue"))
        assertFalse(anonymous.getBoolean("inferred"))
    }

    @Test fun aFrequentLateSpeakerAndReturningCastHavePriorityWhileOtherNamesStayEditable() {
        val raw = "天色暗了。\n林晚说：“一。”\n陆川说：“二。”\n王明说：“三。”\n" +
            "孙青说：“四。”\n李雪说：“五。”\n张伟说：“六。”\n陈月说：“七。”\n" +
            "苏云说：“八。”\n陈晨说：“九。”\n陈晨说：“再来一次。”"
        val b = TxtParser.parse(raw.byteInputStream(), "点名.txt")
        val output = StudioScript.export(b, 0, actors = mapOf("苏云" to "Aiden"))
        val cast = StudioScript.actorAssignments(output)
        assertEquals(setOf("林晚", "陆川", "王明", "孙青", "李雪", "苏云", "陈晨"), cast.keys)
        assertEquals(7, cast.values.toSet().size)
        assertEquals("Aiden", cast["苏云"])
        val array = output.getJSONArray("cues")
        val extra = List(array.length()) { array.getJSONObject(it) }.filter { it.getBoolean("sharedVoice") }
        assertEquals(listOf("张伟", "陈月"), extra.map { it.getString("speaker") })
        val shared = extra.map { it.getString("voice") }.distinct().single()
        assertFalse(shared in cast.values)
        assertFalse(shared == "Vivian")
        val eight = TxtParser.parse(raw.substringBefore("陈晨说").byteInputStream(), "点名.txt")
        assertEquals(8, StudioScript.actorAssignments(StudioScript.export(eight, 0)).values.toSet().size)
    }

    @Test fun speakerSuggestionsRespectQuotationBoundariesAndSceneBreaks() {
        val source = "车站里很暗。\n林晚说：“等等！你在哪里？”\n陆川说：“这里。”\n" +
            "“还好。”\n***\n“过来。”\n" + "雨点敲打着车窗。".repeat(14) + "\n“知道了。”"
        val b = TxtParser.parse(source.byteInputStream(), "候车室.txt")
        val array = StudioScript.export(b, 0).getJSONArray("cues")
        val rows = List(array.length()) { array.getJSONObject(it) }.filter { it.getBoolean("dialogue") }
        assertEquals(listOf(1, 2, 3, 4, 5), rows.map { it.getInt("turn") }.distinct())
        assertEquals(listOf(0, 0, 0, 1, 2), rows.distinctBy { it.getInt("turn") }.map { it.getInt("scene") })
        val imported = parse(pack {
            val row = it.getJSONArray("cues").getJSONObject(4)
            row.put("speaker", "").put("dialogue", true)
        })
        assertEquals("未署名", imported.cues[4].speaker)
        assertFalse("未署名" in imported.actors)
    }

    @Test fun remembersOnlyConsistentEditedActorsAndReadsOlderPacks() {
        val custom = parse(pack {
            val cues = it.getJSONArray("cues")
            repeat(cues.length()) { i ->
                val row = cues.getJSONObject(i)
                when (row.getString("speaker")) {
                    "林晚" -> row.put("voice", "Ono_Anna")
                    "陆川" -> row.put("voice", if (row.getString("emotion") == "EXCITED") "Aiden" else "Dylan")
                }
            }
        })
        assertEquals(mapOf("林晚" to "Ono_Anna"), custom.actors)
        val old = parse(pack {
            val cues = it.getJSONArray("cues")
            repeat(cues.length()) { i -> cues.getJSONObject(i).remove("voice") }
        })
        assertTrue(old.actors.isEmpty())
    }

    @Test fun englishScriptGetsEnglishNarrationWithoutChangingTheRawText() {
        val raw = "Rain came down quietly as the last bus left the empty station."
        val b = TxtParser.parse(raw.byteInputStream(), "Rain.txt")
        val cue = StudioScript.export(b, 0).getJSONArray("cues").getJSONObject(0)
        assertEquals("English", cue.getString("language"))
        assertEquals("Ryan", cue.getString("voice"))
        assertEquals(raw, cue.getString("source"))
    }
}
