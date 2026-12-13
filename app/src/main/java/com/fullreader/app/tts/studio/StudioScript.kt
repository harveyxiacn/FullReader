package com.fullreader.app.tts.studio

import com.fullreader.app.data.format.ParsedBook
import com.fullreader.app.tts.AloudBuilder
import com.fullreader.app.tts.DialogueSplitter
import com.fullreader.app.tts.Emotion
import com.fullreader.app.tts.Gender
import com.fullreader.app.tts.RoleTracker
import com.fullreader.app.tts.Utterance
import org.json.JSONArray
import org.json.JSONObject

/** A script is deliberately self-contained: the renderer never needs the book,
 * library path, private identifiers, or access to the reader's database. */
object StudioScript {
    const val FORMAT = "fullreader.script/1"
    // Increment when chapter extraction or text normalization changes. The
    // chapter/line hashes, not this diagnostic field, determine compatibility.
    const val PARSER_VERSION = 1
    private const val CAST_SIZE = 8
    private val sceneDivider = Regex("(?:^|\\n)[ \\t　]*(?:[*＊#﹡=—_-]{3,}|[◆◇※]{2,})[ \\t　]*(?:\\n|$)")
    internal val actorVoices = setOf(
        "Vivian", "Serena", "Dylan", "Eric", "Uncle_Fu", "Ryan", "Aiden", "Ono_Anna", "Sohee",
    )

    @JvmOverloads
    fun export(
        book: ParsedBook,
        chapter: Int,
        cast: Map<String, String> = emptyMap(),
        actors: Map<String, String> = emptyMap(),
    ): JSONObject {
        val section = book.chapters.getOrNull(chapter) ?: error("找不到本章")
        val begin = section.charOffset.toInt()
        val end = begin + section.charLength
        val source = book.text.substring(begin, end)
        // A script has a complete chapter to work with. Give even a one-line
        // part its own voice if there is room. Break ties by returning cast,
        // then first appearance. The live reader keeps its rolling threshold.
        val known = cast.keys + actors.keys
        var hasAnonymous = false
        val counts = source.lineSequence()
            .flatMap { DialogueSplitter.split(it).asSequence() }
            .filter { it.isDialogue && it.text.isNotBlank() }
            .mapNotNull { it.speaker.also { name -> if (name == null) hasAnonymous = true } }
            .groupingBy { it }.eachCount()
        // In a crowded chapter reserve a shared dialogue actor rather than
        // making every unidentified exchange sound like exposition.
        val seats = if (hasAnonymous || counts.size > CAST_SIZE) CAST_SIZE - 1 else CAST_SIZE
        val tracker = RoleTracker(seats)
        val leads = counts.entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }
                .thenByDescending { it.key in known })
            .take(seats)
        tracker.restore(leads.mapIndexed { i, entry -> entry.key to "R$i" }.toMap())

        val lines = mutableListOf<Utterance>()
        var offset = 0
        while (offset < source.length) {
            val paragraph = AloudBuilder.buildParagraph(
                source, offset, tracker, lines.size, dramaMode = true,
                distinctVoiceRoles = tracker.promotedSpeakers.values.toSet(),
            )
            check(paragraph.endOffset > offset)
            offset = paragraph.endOffset
            for (line in paragraph.utterances) {
                // "嘘……你吓着它了。" needs one breath, not two unrelated takes.
                val previous = lines.lastOrNull()
                if (line.isDialogue && previous != null && previous.isDialogue &&
                    previous.end == line.start && previous.speaker == line.speaker &&
                    line.end - previous.start <= 90 && previous.emotion.emotion == line.emotion.emotion) {
                    lines[lines.lastIndex] = previous.copy(
                        text = previous.text + line.text, end = line.end,
                        spokenText = previous.spokenText + line.spokenText,
                    )
                } else lines += line
            }
        }
        require(lines.size in 1..VoicePack.MAX_CUES) { "本章没有可朗读内容或篇幅过长" }
        val english = book.language.startsWith("en", ignoreCase = true) ||
            (source.none { it in '一'..'鿿' } && source.count { it in 'a'..'z' } > 40)
        val voices = suggestedVoices(tracker, actors, english)
        val narrator = if (english) "Ryan" else "Vivian"
        val anonymous = (if (english) listOf("Aiden", "Serena") else listOf("Serena", "Dylan", "Eric"))
            .plus(actorVoices).firstOrNull { it != narrator && it !in voices.values } ?: narrator
        val cues = JSONArray()
        var lastDialogueEnd = -1
        var scene = 0
        var turn = 0
        lines.forEachIndexed { i, line ->
            val next = lines.getOrNull(i + 1)
            val speaker = line.speaker.orEmpty()
            if (line.isDialogue) {
                val gap = if (lastDialogueEnd >= 0) source.substring(lastDialogueEnd, line.start) else ""
                if (gap.length > 80 || sceneDivider.containsMatchIn(gap) || "\n\n\n" in gap) scene++
                // Multiple sentences within one pair of quotes are one turn,
                // even if the performance changes halfway through.
                if (lastDialogueEnd < 0 || gap.isNotBlank() || '\n' in gap) turn++
                lastDialogueEnd = line.end
            }
            val emotion = if (line.isDialogue) line.emotion.emotion else Emotion.NEUTRAL
            val pause = when {
                next == null -> 420
                line.text.endsWith('：') || line.text.endsWith(':') -> 130
                line.text.endsWith('…') -> 380
                source.substring(line.end, next.start).contains("\n\n") -> 540
                line.isDialogue && next.isDialogue && line.speaker != next.speaker -> 240
                line.isDialogue && next.isDialogue -> 155
                else -> 325
            }
            cues.put(JSONObject()
                .put("start", begin + line.start)
                .put("end", begin + line.end)
                .put("sha256", VoicePack.sha256(line.text))
                .put("source", line.text)
                .put("text", if (!line.isDialogue && line.spokenText.endsWith('：'))
                    line.spokenText.dropLast(1) + "。" else line.spokenText)
                .put("speaker", speaker)
                .put("dialogue", line.isDialogue)
                .apply {
                    if (line.isDialogue) {
                        put("scene", scene)
                        put("turn", turn)
                    }
                }
                .put("inferred", line.inferredSpeaker)
                .put("sharedVoice", speaker.isNotEmpty() && line.role !in voices)
                .put("voice", voices[line.role] ?: if (line.isDialogue) anonymous else narrator)
                .put("language", if (english) "English" else "Chinese")
                .put("seed", if (speaker.isEmpty()) 732 else speaker.hashCode().toLong() and 0xffff_ffffL)
                .put("emotion", emotion.name)
                .put("instruction", direction(line, emotion, english))
                .put("pauseMs", pause))
        }
        return JSONObject()
            .put("format", FORMAT)
            .put("parserVersion", PARSER_VERSION)
            .put("chapter", chapter)
            .put("title", section.title)
            .put("start", begin)
            .put("end", end)
            .put("chapterSha256", VoicePack.sha256(source))
            .put("cues", cues)
    }

    fun actorAssignments(script: JSONObject): Map<String, String> = buildMap {
        val rows = script.getJSONArray("cues")
        for (i in 0 until rows.length()) {
            val row = rows.getJSONObject(i)
            val speaker = row.getString("speaker")
            if (speaker.isNotBlank() && !row.optBoolean("sharedVoice")) put(speaker, row.getString("voice"))
        }
    }

    private fun suggestedVoices(
        tracker: RoleTracker,
        actors: Map<String, String>,
        english: Boolean,
    ): Map<String, String> {
        val free = if (english) mutableListOf("Serena", "Aiden", "Vivian", "Dylan", "Eric", "Ono_Anna", "Sohee", "Uncle_Fu")
            else mutableListOf("Serena", "Dylan", "Eric", "Uncle_Fu", "Ono_Anna", "Sohee", "Ryan", "Aiden")
        // A director may deliberately choose any of the other model voices.
        val narrator = if (english) "Ryan" else "Vivian"
        return buildMap {
            // Allocate returning actors first so a newcomer cannot steal a voice.
            for (role in tracker.badges) {
                val voice = actors[role.speaker] ?: continue
                if (voice in actorVoices && voice != narrator && voice !in values) {
                    free.remove(voice)
                    put(role.roleKey, voice)
                }
            }
            for (role in tracker.badges.sortedBy { it.gender == Gender.UNKNOWN }) {
                if (containsKey(role.roleKey)) continue
                val desired = when (role.gender) {
                    Gender.FEMALE -> listOf("Serena", "Vivian", "Ono_Anna", "Sohee")
                    Gender.MALE -> if (english) listOf("Aiden", "Dylan", "Eric", "Uncle_Fu")
                        else listOf("Dylan", "Eric", "Uncle_Fu", "Ryan", "Aiden")
                    Gender.UNKNOWN -> free
                }
                val voice = desired.firstOrNull { it in free } ?: free.firstOrNull() ?: break
                put(role.roleKey, voice)
                free.remove(voice)
            }
        }
    }

    private fun direction(line: Utterance, emotion: Emotion, english: Boolean): String {
        if (english) return when {
            !line.isDialogue -> "Narrate in a relaxed, warm voice with natural pauses and a steady pace."
            emotion == Emotion.GENTLE -> "Speak softly, almost whispering to a friend close by."
            emotion == Emotion.NEUTRAL -> "Speak to someone beside you in a natural conversational tone."
            else -> "Speak with a distinctly ${emotion.name.lowercase()} tone, as in a real conversation."
        }
        if (!line.isDialogue) return "用清晰自然的普通话讲故事，语速中等，句子连贯，停顿简短，声音温暖而稳定。"
        return when (emotion) {
            Emotion.GENTLE -> "靠近对方，压低嗓音，用很轻柔、带一点气声的普通话小声说话。"
            Emotion.ANGRY -> "用普通话带着克制不住的怒气质问，重读关键词，语气短促有力。"
            Emotion.SAD -> "用普通话低声说，难过得有些哽咽，尾音轻轻落下，别夸张。"
            Emotion.EXCITED -> "像突然发现了意想不到的事，惊喜地用普通话脱口而出，声音明显扬起，语速稍快。"
            Emotion.HAPPY -> "面带笑意，用轻松愉快的普通话自然地回应对方，声音明亮。"
            Emotion.NEUTRAL -> if (line.text.endsWith('？') || line.text.endsWith('?'))
                "用自然的普通话带着疑惑询问对方，语尾微微上扬。"
            else "用自然的普通话和面前的人交谈，松弛平实，像生活中的对话。"
        }
    }
}
