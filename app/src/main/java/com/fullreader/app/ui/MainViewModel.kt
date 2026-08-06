package com.fullreader.app.ui

import android.app.Application
import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fullreader.app.data.AppContainer
import com.fullreader.app.data.books.Book
import com.fullreader.app.data.books.BookFormat
import com.fullreader.app.data.books.BookRepository
import com.fullreader.app.data.books.FileBookRepository
import com.fullreader.app.data.books.BookmarkStore
import com.fullreader.app.data.books.ProgressStore
import com.fullreader.app.data.books.ReadingProgress
import com.fullreader.app.data.format.ParsedBook
import com.fullreader.app.data.text.BookTextCache
import com.fullreader.app.tts.TtsEngine
import com.fullreader.app.tts.TtsSettings
import com.fullreader.app.tts.TtsVoice
import com.fullreader.app.ui.settings.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val container = AppContainer(app)
    private val repo: BookRepository = container.bookRepository

    val settings = SettingsStore(app)

    val books: StateFlow<List<Book>> = repo.books.stateIn(
        viewModelScope, SharingStarted.Eagerly, emptyList()
    )

    val progressStore = ProgressStore(app)
    val bookmarkStore = BookmarkStore(app)

    private val _importing = MutableStateFlow(false)
    val importing: StateFlow<Boolean> = _importing

    private val _toast = MutableStateFlow<String?>(null)
    /** One-shot message for the UI; consume by setting back to null. */
    val toast: StateFlow<String?> = _toast

    fun consumeToast() { _toast.value = null }

    val readerSettings: Flow<SettingsStore.ReaderSettings> = settings.readerSettings
    val ttsSettings: Flow<TtsSettings> = settings.ttsSettings

    /** Parse (or fetch from the shared cache) a book's full text + chapters. */
    suspend fun parsedBook(book: Book): ParsedBook? =
        BookTextCache.load(book, repo)

    // ------------------------------------------------------------------ TTS
    private val _voices = MutableStateFlow<List<TtsVoice>>(emptyList())
    val voices: StateFlow<List<TtsVoice>> = _voices
    private var voicesLoaded = false

    /** Discover device TTS voices once; result cached in [voices]. */
    fun discoverVoices(onDone: () -> Unit = {}) {
        if (voicesLoaded) {
            onDone()
            return
        }
        viewModelScope.launch {
            val found = discoverVoicesOnce()
            _voices.value = found
            voicesLoaded = true
            onDone()
        }
    }

    private suspend fun discoverVoicesOnce(): List<TtsVoice> =
        kotlinx.coroutines.suspendCancellableCoroutine { cont ->
            val engine = TtsEngine(getApplication())
            engine.onReady = { ok ->
                val list = if (ok) engine.listVoices() else emptyList()
                engine.shutdown()
                if (cont.isActive) cont.resume(list)
            }
            engine.init()
        }

    fun importUris(uris: List<Uri>) {
        viewModelScope.launch {
            _importing.value = true
            for (uri in uris) {
                runCatching { importOne(uri) }
                    .onSuccess { _toast.value = "已导入「$it」" }
                    .onFailure { _toast.value = it.message ?: "导入失败" }
            }
            _importing.value = false
        }
    }

    fun importIntent(intent: Intent?) {
        val uris = intent?.clipData?.let { clip ->
            (0 until clip.itemCount).map { clip.getItemAt(it).uri }
        } ?: listOfNotNull(intent?.data)
        if (uris.isNotEmpty()) importUris(uris)
    }

    private suspend fun importOne(uri: Uri): String {
        val resolver = getApplication<Application>().contentResolver
        val displayName = queryDisplayName(resolver, uri) ?: "未命名"
        val size = querySize(resolver, uri)
        val id = FileBookRepository.makeId(uri.toString(), size)

        // Persist read access to the picked document across restarts.
        runCatching {
            getApplication<Application>().contentResolver
                .takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        val book = Book(
            id = id,
            title = displayName.substringBeforeLast('.').ifBlank { displayName },
            author = "",
            format = BookFormat.fromFileName(displayName),
            fileName = displayName,
            sourcePath = uri.toString(),
            sizeBytes = size,
            chapterCount = 0,
        )
        repo.addBook(book)
        return book.title
    }

    fun removeBook(book: Book) {
        viewModelScope.launch {
            repo.removeBook(book.id)
            _toast.value = "已移除「${book.title}」"
        }
    }

    /** Absolute path to the (possibly nonexistent) cover file for a book. */
    fun coverPath(bookId: String): File = repo.coverFile(bookId)

    fun saveProgress(bookId: String, chapterIndex: Int, charOffset: Long) {
        viewModelScope.launch {
            progressStore.save(ReadingProgress(bookId, chapterIndex, charOffset, System.currentTimeMillis()))
        }
    }

    fun updateReaderSettings(s: SettingsStore.ReaderSettings) {
        viewModelScope.launch { settings.setReaderSettings(s) }
    }

    fun updateTtsSettings(s: TtsSettings) {
        viewModelScope.launch { settings.setTtsSettings(s) }
    }

    private suspend fun queryDisplayName(resolver: ContentResolver, uri: Uri): String? =
        withContext(Dispatchers.IO) {
            runCatching {
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
            }.getOrNull()
        }

    private suspend fun querySize(resolver: ContentResolver, uri: Uri): Long =
        withContext(Dispatchers.IO) {
            runCatching {
                resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
                    ?.use { c -> if (c.moveToFirst()) c.getLong(0) else 0L }
                    ?: 0L
            }.getOrDefault(0L)
        }
}
