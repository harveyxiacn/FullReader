package com.fullreader.app.data.books

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/** Stores last reading position per book. */
class ProgressStore(private val context: Context) {

    private val file = File(context.filesDir, "data/progress.json").apply {
        parentFile?.mkdirs()
    }
    private val map = MutableStateFlow(load())

    fun progressOf(bookId: String): ReadingProgress? = map.value[bookId]

    fun progressFlow(bookId: String): Flow<ReadingProgress?> =
        MutableStateFlow(map.value[bookId])

    suspend fun save(progress: ReadingProgress) = withContext(Dispatchers.IO) {
        val next = map.value.toMutableMap()
        next[progress.bookId] = progress
        map.value = next
        persist(next)
    }

    private fun load(): Map<String, ReadingProgress> {
        if (!file.exists()) return emptyMap()
        return runCatching {
            val root = JSONObject(file.readText())
            val keys = root.keys()
            val result = HashMap<String, ReadingProgress>()
            while (keys.hasNext()) {
                val k = keys.next()
                result[k] = ReadingProgress.fromJson(root.getJSONObject(k))
            }
            result
        }.getOrDefault(emptyMap())
    }

    private fun persist(map: Map<String, ReadingProgress>) {
        val root = JSONObject()
        map.forEach { (k, v) -> root.put(k, v.toJson()) }
        file.writeText(root.toString())
    }
}
