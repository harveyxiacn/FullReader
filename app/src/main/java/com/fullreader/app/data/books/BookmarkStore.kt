package com.fullreader.app.data.books

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Stores user bookmarks per book. */
class BookmarkStore(private val context: Context) {

    private val file = File(context.filesDir, "data/bookmarks.json").apply {
        parentFile?.mkdirs()
    }
    private val _all = MutableStateFlow(load())
    val all = _all

    fun bookmarksOf(bookId: String): List<Bookmark> =
        _all.value.filter { it.bookId == bookId }.sortedByDescending { it.createdAt }

    suspend fun add(bookId: String, chapterIndex: Int, charOffset: Long, excerpt: String) {
        val mark = Bookmark(
            id = UUID.randomUUID().toString(),
            bookId = bookId,
            chapterIndex = chapterIndex,
            charOffset = charOffset,
            excerpt = excerpt,
            createdAt = System.currentTimeMillis(),
        )
        withContext(Dispatchers.IO) {
            _all.value = _all.value + mark
            persist(_all.value)
        }
    }

    suspend fun remove(id: String) = withContext(Dispatchers.IO) {
        _all.value = _all.value.filterNot { it.id == id }
        persist(_all.value)
    }

    private fun load(): List<Bookmark> {
        if (!file.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText())
            (0 until arr.length()).map { Bookmark.fromJson(arr.getJSONObject(it)) }
        }.getOrDefault(emptyList())
    }

    private fun persist(list: List<Bookmark>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        file.writeText(arr.toString())
    }
}
