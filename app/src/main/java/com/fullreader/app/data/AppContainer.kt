package com.fullreader.app.data

import android.annotation.SuppressLint
import android.content.Context
import android.util.Log
import com.fullreader.app.data.books.BookRepository
import com.fullreader.app.data.books.BookmarkStore
import com.fullreader.app.data.books.FileBookRepository
import com.fullreader.app.data.books.ProgressStore

/**
 * Simple manual dependency container (kept light on purpose — no DI framework).
 *
 * Both the UI process entry point ([com.fullreader.app.ui.MainViewModel]) and
 * the TTS foreground service ([com.fullreader.app.tts.TtsReadingService])
 * construct their own [AppContainer] — the service predates this class
 * having a public `get`, and changing its call site is out of scope here.
 * Every instance must nonetheless resolve to the *same* [BookRepository] /
 * [ProgressStore] / [BookmarkStore], otherwise a write made from one (e.g.
 * the service saving reading progress while the shelf is backgrounded)
 * would be invisible to the other's in-memory state. To guarantee that
 * without forcing every caller to switch off the plain constructor, the
 * singletons live in the companion object and every constructor call just
 * resolves them.
 */
class AppContainer(context: Context) {

    private val appContext = context.applicationContext

    /** Book library: metadata, cover, chapter/char stats. */
    val bookRepository: BookRepository get() = repositoryFor(appContext)

    /** Reading position per book, shared across the reader UI and the TTS service. */
    val progressStore: ProgressStore get() = progressStoreFor(appContext)

    /** User bookmarks per book. */
    val bookmarkStore: BookmarkStore get() = bookmarkStoreFor(appContext)

    // Not a context leak: every store is built from `applicationContext`
    // (see `appContext` above), which lives exactly as long as the process
    // these singletons live in. Lint cannot follow that through the accessor.
    @SuppressLint("StaticFieldLeak")
    companion object {
        private const val TAG = "AppContainer"

        @Volatile private var repository: BookRepository? = null
        @Volatile private var progress: ProgressStore? = null
        @Volatile private var bookmarks: BookmarkStore? = null

        /** Preferred entry point: a container backed by the process-wide singletons below. */
        fun get(context: Context): AppContainer = AppContainer(context)

        private fun repositoryFor(context: Context): BookRepository =
            repository ?: synchronized(this) {
                repository ?: FileBookRepository(context).also {
                    Log.d(TAG, "BookRepository initialized")
                    repository = it
                }
            }

        private fun progressStoreFor(context: Context): ProgressStore =
            progress ?: synchronized(this) {
                progress ?: ProgressStore(context).also { progress = it }
            }

        private fun bookmarkStoreFor(context: Context): BookmarkStore =
            bookmarks ?: synchronized(this) {
                bookmarks ?: BookmarkStore(context).also { bookmarks = it }
            }
    }
}
