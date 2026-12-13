package com.fullreader.app.tts.studio

import android.content.Context
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import com.fullreader.app.data.books.Book
import com.fullreader.app.data.format.ParsedBook
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

data class VoiceImport(
    val chapters: Set<Int>,
    val lines: Int,
    val actors: Map<String, String>,
    val issues: List<String>,
) {
    fun summary(): String = when {
        issues.isNotEmpty() -> buildString {
            append("导入 ${chapters.size} 章，跳过 ${issues.size} 个文件。")
            for (line in issues.take(4)) append("\n\n$line")
            if (issues.size > 4) append("\n\n另有 ${issues.size - 4} 个文件未导入。")
        }
        chapters.size == 1 -> "已匹配第 ${chapters.first() + 1} 章的 $lines 句配音"
        else -> "已导入 ${chapters.size} 章，共 $lines 句配音，可在目录中筛选"
    }
}

/** Only application-private files and the packaged sample are playable.
 * Call these functions on an IO dispatcher. */
class StudioStore(private val context: Context) {
    private fun directory(id: String) =
        File(context.noBackupFilesDir, "voice-packs/${VoicePack.sha256(id)}")

    private fun file(id: String, chapter: Int) = File(directory(id), "$chapter.frvoice")

    /** Scan only directories created by imports. Most books on a large shelf
     * have no recording, so avoid a filesystem lookup per book. */
    fun recordedBookIds(books: List<Book>): Set<String> {
        val dirs = File(context.noBackupFilesDir, "voice-packs").listFiles()
            ?.filter { dir -> dir.isDirectory && dir.list()?.any { chapterIndex(it) != null } == true }
            ?.mapTo(hashSetOf()) { it.name }.orEmpty()
        return books.mapNotNullTo(mutableSetOf()) { book ->
            book.id.takeIf { book.isSample || (dirs.isNotEmpty() && VoicePack.sha256(it) in dirs) }
        }
    }

    private fun chapterIndex(name: String) = name.takeIf { it.endsWith(".frvoice") }
        ?.removeSuffix(".frvoice")?.toIntOrNull()?.takeIf { it >= 0 }

    /** Snapshot once per session. No file-system access on the audio callback
     * or before every paragraph during a long listen. */
    fun recordedChapters(book: Book): Set<Int> = buildSet {
        if (book.isSample) add(0)
        directory(book.id).list()?.mapNotNullTo(this, ::chapterIndex)
    }

    fun removeBook(id: String) {
        directory(id).deleteRecursively()
    }

    fun removeChapter(id: String, chapter: Int) {
        val pack = file(id, chapter)
        check(!pack.exists() || pack.delete()) { "无法移除配音文件" }
    }

    /** Validate and replace one chapter at a time. The first valid file for a
     * chapter wins and a broken file never blocks unrelated recordings. */
    suspend fun installAll(uris: List<Uri>, book: Book, parsed: ParsedBook,
                           onProgress: (Int, Int) -> Unit): VoiceImport {
        val selected = uris.distinct()
        val chapters = linkedSetOf<Int>()
        val issues = mutableListOf<String>()
        val actors = mutableMapOf<String, String>()
        var lines = 0
        selected.forEachIndexed { i, uri ->
            onProgress(i, selected.size)
            try {
                val pack = withContext(Dispatchers.IO) { install(uri, book, parsed, chapters) }
                chapters += pack.chapter
                lines += pack.cues.size
                actors.putAll(pack.actors)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val reason = if (e is IllegalArgumentException || e is IllegalStateException)
                    e.message ?: "文件不可用" else "读取失败，请检查文件和存储空间"
                issues += "文件 ${i + 1} · $reason"
            }
        }
        return VoiceImport(chapters, lines, actors, issues)
    }

    private fun install(uri: Uri, book: Book, parsed: ParsedBook, installed: Set<Int>): VoicePack {
        val dir = directory(book.id)
        check(dir.isDirectory || dir.mkdirs()) { "无法创建配音目录" }
        val temp = File.createTempFile("voice-", ".tmp", dir)
        try {
            val source = context.contentResolver.openInputStream(uri) ?: error("无法打开配音包")
            source.use { input ->
                temp.outputStream().buffered().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    var size = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        size += read
                        require(size <= VoicePack.MAX_FILE_BYTES) { "单章配音包不能超过 160 MB" }
                        out.write(buffer, 0, read)
                    }
                }
            }
            val pack = temp.inputStream().use { VoicePack.read(it, temp.length(), parsed) }
            require(pack.chapter !in installed) { "本次已导入第 ${pack.chapter + 1} 章，重复文件已跳过" }
            val metadata = MediaMetadataRetriever()
            try {
                temp.inputStream().use {
                    metadata.setDataSource(it.fd, pack.audioOffset, pack.audioBytes)
                    val duration = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                    require(duration != null && kotlin.math.abs(duration - pack.durationMs) <= 500 &&
                        metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes" &&
                        metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) != "yes") {
                        "音频无法解码或时长与台词不符"
                    }
                }
            } finally {
                metadata.release()
            }
            Files.move(temp.toPath(), file(book.id, pack.chapter).toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            return pack
        } finally {
            temp.delete()
        }
    }

    /** Validation and playback use the same open descriptor. Replacing an
     * imported file during a session cannot swap out the current recording. */
    fun open(book: Book, parsed: ParsedBook, chapter: Int, player: MediaPlayer): VoicePack {
        val installed = file(book.id, chapter)
        if (installed.isFile) {
            return FileInputStream(installed).use { stream ->
                val pack = VoicePack.read(stream, stream.channel.size(), parsed)
                require(pack.chapter == chapter)
                player.setDataSource(stream.fd, pack.audioOffset, pack.audioBytes)
                pack
            }
        }
        require(book.isSample && chapter == 0) { "本章还没有演绎音轨" }
        return context.assets.openFd("rain_scene.frvoice").use { asset ->
            // An AssetFileDescriptor stream reads just the bounded asset.
            asset.createInputStream().use { input ->
                val pack = VoicePack.read(input, asset.length, parsed, verifyAudio = false)
                require(pack.chapter == chapter)
                player.setDataSource(asset.fileDescriptor, asset.startOffset + pack.audioOffset, pack.audioBytes)
                pack
            }
        }
    }
}
