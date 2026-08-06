package com.fullreader.app.data.text

import com.fullreader.app.data.books.Book
import com.fullreader.app.data.books.BookRepository
import com.fullreader.app.data.format.BookParser
import com.fullreader.app.data.format.ParsedBook
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Small in-memory LRU cache of parsed book text, shared by the reader UI and
 * the TTS reading service (same process), so a large book is parsed only once.
 */
object BookTextCache {

    private const val MAX_ENTRIES = 4
    private val cache = object : LinkedHashMap<String, ParsedBook>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ParsedBook>?): Boolean =
            size > MAX_ENTRIES
    }

    fun get(bookId: String): ParsedBook? = synchronized(this) { cache[bookId] }

    /** Parse (or fetch from cache) the book. Returns null on parse failure. */
    suspend fun load(book: Book, repository: BookRepository): ParsedBook? {
        synchronized(this) { cache[book.id]?.let { return it } }
        val stream = repository.openBookStream(book) ?: return null
        val parsed = withContext(Dispatchers.IO) {
            runCatching { BookParser.parse(stream, book.fileName) }.getOrNull()
        }
        if (parsed != null) synchronized(this) { cache[book.id] = parsed }
        return parsed
    }

    fun put(bookId: String, parsed: ParsedBook) = synchronized(this) { cache[bookId] = parsed }

    fun clear() = synchronized(this) { cache.clear() }
}
