package com.fullreader.app.data.books

import android.content.Context
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/**
 * Book library backed by JSON files under internal storage.
 * Sources can be SAF content URIs, absolute paths or bundled assets.
 */
interface BookRepository {
    val books: Flow<List<Book>>

    /**
     * Bumped every time [saveCover] rewrites a cover file. Covers are
     * addressed by a stable path ([coverFile]), so callers that cache images
     * by path (Coil, etc.) need this counter in their request key to notice
     * a cover that was replaced after the book was first imported.
     */
    val coverVersion: StateFlow<Int>

    suspend fun addBook(book: Book)
    suspend fun removeBook(bookId: String)
    suspend fun updateChapterCount(bookId: String, count: Int)

    /** Persists chapter count on the [Book] and char count in the side-car stats file; call once a parse completes. */
    suspend fun updateBookStats(book: Book, charCount: Int)

    /** Writes [bytes] to [coverFile] on IO and bumps [coverVersion] on success. */
    suspend fun saveCover(bookId: String, bytes: ByteArray)

    /** Generic persist + re-emit; use when more than one field of [book] changed. */
    suspend fun updateBook(book: Book)

    /** Char count recorded by the most recent [updateBookStats] call, or 0 if the book was never parsed. */
    fun charCountOf(bookId: String): Int

    fun getBook(bookId: String): Book?
    fun openBookStream(book: Book): InputStream?
    fun bookDir(bookId: String): File
    fun coverFile(bookId: String): File

    /** Per-book directory for [com.fullreader.app.data.text.BookTextCache]'s on-disk parsed-text cache. */
    fun parsedCacheDir(bookId: String): File
}

class FileBookRepository(private val context: Context) : BookRepository {

    private val dir = File(context.filesDir, "books").apply { mkdirs() }
    private val statsFile = File(dir, STATS_FILE_NAME)

    private val _books = MutableStateFlow<List<Book>>(loadAll())
    override val books: Flow<List<Book>> = _books

    private val _coverVersion = MutableStateFlow(0)
    override val coverVersion: StateFlow<Int> = _coverVersion

    private val _charCounts = MutableStateFlow(loadStats())
    private val writeMutex = Mutex()

    private suspend fun mutate(block: () -> Unit) = withContext(Dispatchers.IO) {
        writeMutex.withLock { block() }
    }

    override fun getBook(bookId: String): Book? =
        _books.value.firstOrNull { it.id == bookId }

    override suspend fun addBook(book: Book) {
        mutate {
            writeBook(book)
            _books.value = (listOf(book) + _books.value.filterNot { it.id == book.id })
                .sortedByDescending { it.addedAt }
        }
    }

    override suspend fun removeBook(bookId: String) {
        mutate {
            dir.resolve("$bookId.json").delete()
            dir.resolve(bookId).deleteRecursively()
            coverFile(bookId).delete()
            parsedCachePath(bookId).deleteRecursively()
            _books.value = _books.value.filterNot { it.id == bookId }
            if (_charCounts.value.containsKey(bookId)) {
                val next = _charCounts.value - bookId
                _charCounts.value = next
                runCatching { persistStats(next) }
            }
        }
    }

    override suspend fun updateChapterCount(bookId: String, count: Int) {
        mutate {
            val updated = getBook(bookId)?.copy(chapterCount = count) ?: return@mutate
            writeBook(updated)
            _books.value = _books.value.map { if (it.id == bookId) updated else it }
        }
    }

    override suspend fun updateBookStats(book: Book, charCount: Int) {
        mutate {
            if (getBook(book.id) == null) return@mutate
            val next = _charCounts.value + (book.id to charCount)
            writeBook(book)
            _charCounts.value = next
            runCatching { persistStats(next) }
            _books.value = _books.value.map { if (it.id == book.id) book else it }
        }
    }

    override suspend fun saveCover(bookId: String, bytes: ByteArray) {
        mutate {
            if (getBook(bookId) != null && runCatching { coverFile(bookId).writeBytes(bytes) }.isSuccess) {
                _coverVersion.value++
            }
        }
    }

    override suspend fun updateBook(book: Book) {
        mutate {
            if (getBook(book.id) == null) return@mutate
            writeBook(book)
            _books.value = _books.value.map { if (it.id == book.id) book else it }
        }
    }

    override fun charCountOf(bookId: String): Int = _charCounts.value[bookId] ?: 0

    override fun openBookStream(book: Book): InputStream? {
        val path = book.sourcePath
        return when {
            path.startsWith("asset://") -> {
                val asset = path.removePrefix("asset://")
                runCatching { context.assets.open(asset) }.getOrNull()
            }
            path.startsWith("content://") -> {
                runCatching {
                    context.contentResolver.openInputStream(Uri.parse(path))?.buffered()
                }.getOrNull()
            }
            path.startsWith("file://") -> {
                runCatching { File(Uri.parse(path).path!!).inputStream().buffered() }.getOrNull()
            }
            else -> runCatching { File(path).inputStream().buffered() }.getOrNull()
        }
    }

    override fun bookDir(bookId: String): File =
        File(dir, bookId).apply { mkdirs() }

    override fun coverFile(bookId: String): File =
        File(dir, "cover_$bookId.jpg")

    override fun parsedCacheDir(bookId: String): File =
        parsedCachePath(bookId).apply { mkdirs() }

    private fun parsedCachePath(bookId: String): File =
        File(context.filesDir, "cache/parsed/$bookId")

    private fun writeBook(book: Book) {
        writeAtomic(dir.resolve("${book.id}.json"), book.toJson().toString(2))
    }

    /** Keep the initial load synchronous (constructor-time), but never let a corrupt file or listing failure crash startup. */
    private fun loadAll(): List<Book> = runCatching {
        val list = ArrayList<Book>()
        dir.listFiles { f -> f.isFile && f.extension == "json" && f.name != STATS_FILE_NAME }
            ?.forEach { f ->
                runCatching {
                    list.add(Book.fromJson(JSONObject(f.readText())))
                }.onFailure { Log.w("BookRepo", "skip bad book file $f", it) }
            }
        list.sortedByDescending { it.addedAt }
    }.getOrDefault(emptyList())

    private fun loadStats(): Map<String, Int> {
        if (!statsFile.exists()) return emptyMap()
        return runCatching {
            val root = JSONObject(statsFile.readText())
            val result = HashMap<String, Int>()
            val keys = root.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                result[k] = root.optInt(k, 0)
            }
            result
        }.getOrDefault(emptyMap())
    }

    private fun persistStats(map: Map<String, Int>) {
        val root = JSONObject()
        map.forEach { (k, v) -> root.put(k, v) }
        writeAtomic(statsFile, root.toString())
    }

    /** Write via a temp file then rename, so a process kill mid-write can't leave a truncated/corrupt file. */
    private fun writeAtomic(target: File, content: String) {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeText(content)
        if (!tmp.renameTo(target)) {
            target.writeText(content)
            tmp.delete()
        }
    }

    companion object {
        private const val STATS_FILE_NAME = "stats.json"

        fun makeId(path: String, size: Long): String {
            val digest = MessageDigest.getInstance("SHA-1")
                .digest("$path|$size".toByteArray())
            return digest.joinToString("") { "%02x".format(it) }.substring(0, 20)
        }
    }
}
