package com.fullreader.app.data.books

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/**
 * Stores last reading position per book.
 *
 * The in-memory map updates synchronously on every [save] so the bookshelf's
 * progress bars can observe [all] reactively, but the JSON file is only
 * flushed to disk at most every [Shared.WRITE_INTERVAL_MS] — a reader that
 * turns pages rapidly would otherwise hit the filesystem on every page.
 * Callers that are about to go away (e.g. the reader screen on dispose)
 * should call [flush] so the very latest position is never silently dropped.
 */
class ProgressStore(context: Context) {

    init {
        // Both the reader UI (via AppContainer) and the TTS foreground
        // service construct their own ProgressStore. Without routing every
        // instance's state through this process-wide singleton, each would
        // hold its own copy of the position map loaded at construction time,
        // so progress saved by one (e.g. TTS advancing while reading aloud)
        // would never reactively reach the other's bookshelf progress bar.
        Shared.ensureInit(context.applicationContext)
    }

    val all: StateFlow<Map<String, ReadingProgress>> get() = Shared.all

    /** Non-reactive read for one-shot lookups (the reader's initial resume). */
    fun progressOf(bookId: String): ReadingProgress? = Shared.all.value[bookId]

    /** Reactive per-book view, e.g. for a bookshelf progress bar. */
    fun progressFlow(bookId: String): Flow<ReadingProgress?> = Shared.all.map { it[bookId] }

    /** Fraction read so far, 0..1; 0 when there's no progress yet or [totalChars] is unknown. */
    fun fractionOf(bookId: String, totalChars: Int): Float = Shared.fractionOf(bookId, totalChars)

    /** Epoch millis of the last saved position, or 0 if the book was never read. */
    fun lastReadAt(bookId: String): Long = Shared.all.value[bookId]?.updatedAt ?: 0L

    /**
     * Update the in-memory position immediately (so [all] observers see it
     * right away) and persist to disk if enough time passed since the last
     * write; otherwise the write is coalesced into the next [save] or [flush].
     */
    suspend fun save(progress: ReadingProgress) = Shared.save(progress)

    /** Force the latest in-memory state to disk. Call on reader dispose so nothing is lost. */
    suspend fun flush() = Shared.flush()

    /** Process-wide backing state; see the class-level KDoc for why this indirection exists. */
    private object Shared {
        const val WRITE_INTERVAL_MS = 2000L

        private lateinit var file: File
        private val writeLock = Mutex()
        private val _all = MutableStateFlow<Map<String, ReadingProgress>>(emptyMap())
        val all: StateFlow<Map<String, ReadingProgress>> = _all.asStateFlow()

        @Volatile private var initialized = false
        @Volatile private var lastWriteAt = 0L

        fun ensureInit(context: Context) {
            if (initialized) return
            synchronized(this) {
                if (initialized) return
                file = File(context.filesDir, "data/progress.json").apply { parentFile?.mkdirs() }
                _all.value = load()
                initialized = true
            }
        }

        fun fractionOf(bookId: String, totalChars: Int): Float {
            if (totalChars <= 0) return 0f
            val offset = _all.value[bookId]?.charOffset ?: return 0f
            return (offset.toFloat() / totalChars).coerceIn(0f, 1f)
        }

        suspend fun save(progress: ReadingProgress) {
            _all.update { it + (progress.bookId to progress) }
            val now = System.currentTimeMillis()
            if (now - lastWriteAt >= WRITE_INTERVAL_MS) {
                persistNow()
            }
        }

        suspend fun flush() {
            persistNow()
        }

        private suspend fun persistNow() = withContext(Dispatchers.IO) {
            // Reader disposal and a service stop can flush the same file together.
            writeLock.withLock {
                lastWriteAt = System.currentTimeMillis()
                runCatching { persist(_all.value) }
            }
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

        /** Write via a temp file then rename, so a process kill mid-write can't corrupt [file]. */
        private fun persist(map: Map<String, ReadingProgress>) {
            val root = JSONObject()
            map.forEach { (k, v) -> root.put(k, v.toJson()) }
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(root.toString())
            if (!tmp.renameTo(file)) {
                // Cross-filesystem rename or a stale existing target — fall back to a direct write.
                file.writeText(root.toString())
                tmp.delete()
            }
        }
    }
}
