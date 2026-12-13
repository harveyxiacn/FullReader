package com.fullreader.app.tts.studio

import com.fullreader.app.data.format.ParsedBook
import com.fullreader.app.tts.Emotion
import org.json.JSONObject
import java.io.DataInputStream
import java.io.InputStream
import java.security.MessageDigest

/** Both ends use absolute UTF-16 positions, exactly like the reader. */
data class TrackCue(
    val start: Int,
    val end: Int,
    val atMs: Int,
    val speaker: String,
    val emotion: Emotion,
    val inferred: Boolean,
)

/** A single contiguous chapter recording. Never infer times from text length. */
data class VoicePack(
    val chapter: Int,
    val cues: List<TrackCue>,
    val durationMs: Int,
    val audioOffset: Long,
    val audioBytes: Long,
    /** Optional in v1. A director's final casting overrides script suggestions. */
    val actors: Map<String, String> = emptyMap(),
) {
    fun atTime(ms: Int): Int {
        val i = cues.binarySearchBy(ms) { it.atMs }
        return if (i >= 0) i else (-i - 2).coerceAtLeast(0)
    }

    /** For an omitted speech tag (or whitespace), select the next audible line. */
    fun atOffset(offset: Long): Int {
        val i = cues.binarySearchBy(offset) { it.end.toLong() }
        return (if (i >= 0) i + 1 else -i - 1).coerceAtMost(cues.lastIndex)
    }

    companion object {
        const val FORMAT = "fullreader.voice/1"
        const val MAX_CUES = 12_000
        const val MAX_DURATION_MS = 3 * 60 * 60 * 1000
        const val MAX_FILE_BYTES = 160L * 1024 * 1024
        private const val MAX_INDEX_BYTES = 4 * 1024 * 1024
        private const val MAGIC = "FRVOICE1"

        // Android JSONObject.getInt coerces fractional numbers, strings and
        // oversized Longs. A timestamp or document offset must be exact.
        private fun JSONObject.index(key: String): Int {
            val value = opt(key)
            require(value is Int && value >= 0 || value is Long && value in 0L..Int.MAX_VALUE.toLong()) {
                "配音包位置或时间格式错误"
            }
            return (value as Number).toInt()
        }

        /** Fixed envelope: magic, big-endian header length, JSON and exactly
         * one audio payload. The importer never unpacks archive paths. */
        fun read(input: InputStream, length: Long, book: ParsedBook, verifyAudio: Boolean = true): VoicePack {
            require(length in 13..MAX_FILE_BYTES) { "配音包大小异常" }
            val data = DataInputStream(input.buffered())
            val magic = ByteArray(MAGIC.length).also(data::readFully)
            require(String(magic, Charsets.US_ASCII) == MAGIC) { "请选择 FullReader 的 .frvoice 配音包" }
            val size = data.readInt()
            val audioOffset = MAGIC.length + 4L + size
            require(size in 2..MAX_INDEX_BYTES && audioOffset < length) { "配音包目录不完整" }
            val header = JSONObject(String(ByteArray(size).also(data::readFully), Charsets.UTF_8))
            require(header.getString("format") == FORMAT) { "配音包版本不受支持" }
            val chapter = header.index("chapter")
            val number = chapter + 1L
            val section = book.chapters.getOrNull(chapter) ?: error("本书没有第 ${number} 章，请核对配音包")
            val begin = section.charOffset.toInt()
            val end = begin + section.charLength
            // Earlier chapters may shift, e.g. after repairing a preface.
            // Rebase only a byte-for-byte identical chapter at the same index.
            val originalBegin = header.index("start")
            val originalEnd = header.index("end")
            require(originalEnd - originalBegin == end - begin &&
                header.getString("chapterSha256") == sha256(book.text.substring(begin, end))) {
                val old = header.optInt("parserVersion", 0) in 1 until StudioScript.PARSER_VERSION
                val reason = if (old) "旧版分章结果与本书不符" else "配音包与本书正文不匹配"
                "第 ${number} 章$reason，请从手机导出本章脚本后重新制作"
            }
            val duration = header.index("durationMs")
            require(duration in 100..MAX_DURATION_MS) { "音轨时长异常" }
            val entries = header.getJSONArray("cues")
            require(entries.length() in 1..MAX_CUES) { "配音包台词数量异常" }
            val cues = ArrayList<TrackCue>(entries.length())
            val actors = mutableMapOf<String, String>()
            val mixed = mutableSetOf<String>()
            var lastEnd = begin
            var lastMs = -1
            for (i in 0 until entries.length()) {
                val row = entries.getJSONObject(i)
                val from = row.index("start")
                val to = row.index("end")
                require(from >= originalBegin && to > from && to <= originalEnd) {
                    "第 ${number} 章第 ${i + 1} 句超出原章节范围"
                }
                val start = begin + (from - originalBegin)
                val stop = begin + (to - originalBegin)
                val at = row.index("atMs")
                require(start >= lastEnd && stop > start && stop <= end && stop - start <= 2048 &&
                    at > lastMs && at < duration && (i > 0 || at == 0)) { "第 ${i + 1} 句位置异常" }
                require(row.getString("sha256") == sha256(book.text.substring(start, stop))) {
                    "第 ${number} 章第 ${i + 1} 句与原文不匹配"
                }
                val speaker = row.optString("speaker").trim()
                require(speaker.length <= 40 && speaker.none { it.isISOControl() }) { "角色名格式有误" }
                // Old packs don't include voice ids. Ignore unrecognized ids
                // and single-line guest takes rather than changing future casts.
                val voice = row.optString("voice")
                if (speaker.isNotBlank() && '|' !in speaker && voice in StudioScript.actorVoices) {
                    if (actors.getOrPut(speaker) { voice } != voice) mixed += speaker
                }
                val label = if (speaker.isEmpty() && row.optBoolean("dialogue")) "未署名" else speaker
                cues += TrackCue(start, stop, at, label, Emotion.valueOf(row.getString("emotion")),
                    row.optBoolean("inferred", false))
                lastEnd = stop
                lastMs = at
            }
            val bytes = length - audioOffset
            require(header.index("audioBytes").toLong() == bytes && bytes > 64) { "音频长度不符，配音包可能未传输完整" }
            if (verifyAudio) {
                val digest = MessageDigest.getInstance("SHA-256")
                val buffer = ByteArray(64 * 1024)
                var remaining = bytes
                while (remaining > 0) {
                    val n = data.read(buffer, 0, minOf(remaining, buffer.size.toLong()).toInt())
                    require(n > 0) { "配音包被截断" }
                    digest.update(buffer, 0, n)
                    remaining -= n
                }
                require(data.read() == -1 && digest.digest().hex() == header.getString("audioSha256")) {
                    "音频校验失败，请重新传输配音包"
                }
            }
            return VoicePack(chapter, cues, duration, audioOffset, bytes, actors - mixed)
        }

        fun sha256(text: String): String =
            MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8)).hex()

        private fun ByteArray.hex(): String = buildString(size * 2) {
            val digits = "0123456789abcdef"
            for (b in this@hex) {
                append(digits[b.toInt() ushr 4 and 15])
                append(digits[b.toInt() and 15])
            }
        }
    }
}
