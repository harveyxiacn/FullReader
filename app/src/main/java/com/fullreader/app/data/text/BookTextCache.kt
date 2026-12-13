package com.fullreader.app.data.text

import com.fullreader.app.data.books.Book
import com.fullreader.app.data.books.BookChapter
import com.fullreader.app.data.books.BookFormat
import com.fullreader.app.data.books.BookRepository
import com.fullreader.app.data.format.BookParser
import com.fullreader.app.data.format.ParsedBook
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Cache of parsed book text, shared by the reader UI and the TTS reading
 * service (same process), so a large book is parsed only once.
 *
 * Two layers: a small in-memory LRU for the current session, and an on-disk
 * cache (plain text + chapter table) under each book's
 * [BookRepository.parsedCacheDir], so a large TXT/PDF isn't re-parsed from
 * scratch just because the process was killed. Every disk operation is
 * wrapped in [runCatching] — a cache failure must never prevent the book
 * from being read.
 */
object BookTextCache {

    private const val MAX_ENTRIES = 4
    private const val MAX_CACHE_TEXT_BYTES = 32L * 1024 * 1024 // 32 MB; larger books skip the disk cache

    private val cache = object : LinkedHashMap<String, ParsedBook>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ParsedBook>?): Boolean =
            size > MAX_ENTRIES
    }

    /** Remembered from the last [load] call so [invalidate]/[clear] can reach the disk cache without needing their own repository reference. */
    @Volatile private var diskCacheRoot: File? = null

    fun get(bookId: String): ParsedBook? = synchronized(this) { cache[bookId] }

    /** Parse (or fetch from memory/disk cache) the book. Returns null on parse failure. */
    suspend fun load(book: Book, repository: BookRepository): ParsedBook? {
        synchronized(this) { cache[book.id]?.let { return it } }

        val fromDisk = withContext(Dispatchers.IO) {
            runCatching { readDiskCache(book, repository) }.getOrNull()
        }
        if (fromDisk != null) {
            synchronized(this) { cache[book.id] = fromDisk }
            return fromDisk
        }

        val parsed = withContext(Dispatchers.IO) {
            runCatching {
                repository.openBookStream(book)?.use { BookParser.parse(it, book.fileName) }
            }.getOrNull()
        }
        if (parsed != null) {
            synchronized(this) { cache[book.id] = parsed }
            withContext(Dispatchers.IO) {
                runCatching { writeDiskCache(book, repository, parsed) }
            }
        }
        return parsed
    }

    fun put(bookId: String, parsed: ParsedBook) = synchronized(this) { cache[bookId] = parsed }

    /** Drop both the memory and disk cache entries for [bookId], e.g. after re-importing a replaced file. */
    suspend fun invalidate(bookId: String) {
        synchronized(this) { cache.remove(bookId) }
        withContext(Dispatchers.IO) {
            runCatching { diskCacheRoot?.let { File(it, bookId).deleteRecursively() } }
        }
    }

    /** Drop everything: the in-memory LRU plus every book's on-disk parsed cache. */
    suspend fun clear() {
        synchronized(this) { cache.clear() }
        withContext(Dispatchers.IO) {
            runCatching { diskCacheRoot?.deleteRecursively() }
        }
    }

    // --------------------------------------------------------------- disk IO

    private fun readDiskCache(book: Book, repository: BookRepository): ParsedBook? {
        val cacheDir = repository.parsedCacheDir(book.id)
        diskCacheRoot = cacheDir.parentFile
        val metaFile = File(cacheDir, "meta.json")
        val textFile = File(cacheDir, "text.txt")
        val chaptersFile = File(cacheDir, "chapters.json")
        if (!metaFile.exists() || !textFile.exists() || !chaptersFile.exists()) return null

        val meta = JSONObject(metaFile.readText())
        // Source file size doubles as a cheap invalidation key: a replaced
        // file (same book id, different content) won't match and falls
        // through to a fresh parse below.
        if (meta.optLong("sourceSize", -1L) != book.sizeBytes) return null
        if (book.format in setOf(BookFormat.MOBI, BookFormat.AZW3) && meta.optInt("mobiVersion") < 2) return null

        val text = textFile.readText()
        val chaptersArr = JSONArray(chaptersFile.readText())
        val chapters = (0 until chaptersArr.length()).map { i ->
            val o = chaptersArr.getJSONObject(i)
            BookChapter(
                index = i,
                title = o.getString("title"),
                charOffset = o.getLong("charOffset"),
                charLength = o.getInt("charLength"),
            )
        }.toMutableList()
        val first = chapters.firstOrNull()
        if (first != null && first.charOffset in 1..text.length.toLong()) {
            val prefix = first.charOffset.toInt()
            if (text.take(prefix).isBlank()) {
                chapters[0] = first.copy(charOffset = 0L, charLength = first.charLength + prefix)
            } else {
                chapters.add(0, BookChapter(0, "前言", 0L, prefix))
                for (i in 1 until chapters.size) chapters[i] = chapters[i].copy(index = i)
            }
        }
        return ParsedBook(
            title = meta.optString("title", book.title),
            author = meta.optString("author", book.author),
            language = meta.optString("language", book.language),
            description = meta.optString("description", book.description),
            text = text,
            chapters = chapters,
            coverBytes = null, // already written to disk by MainViewModel on first parse; not re-cached here
            formatName = book.format.name,
        )
    }

    private fun writeDiskCache(book: Book, repository: BookRepository, parsed: ParsedBook) {
        val cacheDir = repository.parsedCacheDir(book.id)
        diskCacheRoot = cacheDir.parentFile

        val textBytes = parsed.text.toByteArray(Charsets.UTF_8)
        if (textBytes.size > MAX_CACHE_TEXT_BYTES) return // too large — keep memory cache only, skip disk

        File(cacheDir, "text.txt").writeBytes(textBytes)

        val chaptersArr = JSONArray()
        parsed.chapters.forEach { c ->
            chaptersArr.put(
                JSONObject()
                    .put("index", c.index)
                    .put("title", c.title)
                    .put("charOffset", c.charOffset)
                    .put("charLength", c.charLength)
            )
        }
        File(cacheDir, "chapters.json").writeText(chaptersArr.toString())

        val meta = JSONObject()
            .put("mobiVersion", 2)
            .put("title", parsed.title)
            .put("author", parsed.author)
            .put("language", parsed.language)
            .put("description", parsed.description)
            .put("sourceSize", book.sizeBytes)
            .put("textLength", parsed.text.length)
        File(cacheDir, "meta.json").writeText(meta.toString())
    }
}
