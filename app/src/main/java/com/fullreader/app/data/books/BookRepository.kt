package com.fullreader.app.data.books

import android.content.Context
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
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
    suspend fun addBook(book: Book)
    suspend fun removeBook(bookId: String)
    suspend fun updateChapterCount(bookId: String, count: Int)
    fun getBook(bookId: String): Book?
    fun openBookStream(book: Book): InputStream?
    fun bookDir(bookId: String): File
    fun coverFile(bookId: String): File
}

class FileBookRepository(private val context: Context) : BookRepository {

    private val dir = File(context.filesDir, "books").apply { mkdirs() }
    private val _books = MutableStateFlow<List<Book>>(loadAll())
    override val books: Flow<List<Book>> = _books

    override fun getBook(bookId: String): Book? =
        _books.value.firstOrNull { it.id == bookId }

    override suspend fun addBook(book: Book) {
        withContext(Dispatchers.IO) {
            writeBook(book)
            _books.value = (listOf(book) + _books.value.filterNot { it.id == book.id })
                .sortedByDescending { it.addedAt }
        }
    }

    override suspend fun removeBook(bookId: String) {
        withContext(Dispatchers.IO) {
            dir.resolve("$bookId.json").delete()
            dir.resolve("$bookId").deleteRecursively()
            coverFile(bookId).delete()
            _books.value = _books.value.filterNot { it.id == bookId }
        }
    }

    override suspend fun updateChapterCount(bookId: String, count: Int) {
        val existing = getBook(bookId) ?: return
        val updated = existing.copy(chapterCount = count)
        withContext(Dispatchers.IO) {
            writeBook(updated)
            _books.value = _books.value.map { if (it.id == bookId) updated else it }
        }
    }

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

    private fun writeBook(book: Book) {
        val target = dir.resolve("${book.id}.json")
        target.writeText(book.toJson().toString(2))
    }

    private fun loadAll(): List<Book> {
        val list = ArrayList<Book>()
        dir.listFiles { f -> f.extension == "json" }?.forEach { f ->
            runCatching {
                list.add(Book.fromJson(JSONObject(f.readText())))
            }.onFailure { Log.w("BookRepo", "skip bad book file $f", it) }
        }
        return list.sortedByDescending { it.addedAt }
    }

    companion object {
        fun makeId(path: String, size: Long): String {
            val digest = MessageDigest.getInstance("SHA-1")
                .digest("$path|$size".toByteArray())
            return digest.joinToString("") { "%02x".format(it) }.substring(0, 20)
        }

        fun writeBookListForTesting(context: Context, books: List<Book>) {
            // no-op production stub
        }
    }
}
