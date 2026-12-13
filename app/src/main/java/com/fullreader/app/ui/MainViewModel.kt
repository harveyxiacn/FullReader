package com.fullreader.app.ui

import android.app.Application
import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fullreader.app.data.AppContainer
import com.fullreader.app.tts.studio.StudioStore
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Collections
import kotlin.coroutines.resume

/** One text-search match: absolute char offset into the parsed book, the chapter it falls in, and a short preview excerpt. */
data class SearchHit(
    val offset: Int,
    val chapterIndex: Int,
    val chapterTitle: String,
    val excerpt: String,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val container = AppContainer.get(app)
    private val repo: BookRepository = container.bookRepository

    val settings = SettingsStore(app)

    val books: StateFlow<List<Book>> = repo.books.stateIn(
        viewModelScope, SharingStarted.Eagerly, emptyList()
    )

    // Routed through the shared container (not constructed directly) so the
    // reader UI and the TTS service observe/save the same underlying state.
    val progressStore: ProgressStore = container.progressStore
    val bookmarkStore: BookmarkStore = container.bookmarkStore

    /** Reactive view of every book's reading position, for bookshelf progress bars. */
    val progress: StateFlow<Map<String, ReadingProgress>> = progressStore.all

    data class ImportProgress(val processed: Int, val total: Int)
    private val importMutex = Mutex()
    private val _importProgress = MutableStateFlow<ImportProgress?>(null)
    val importProgress: StateFlow<ImportProgress?> = _importProgress

    data class VoiceRequest(val uris: List<Uri>, val candidateIds: Set<String>)
    data class VoiceReceipt(val book: Book, val summary: String, val chapter: Int?, val offset: Long?)
    private val _voiceRequest = MutableStateFlow<VoiceRequest?>(null)
    val voiceRequest: StateFlow<VoiceRequest?> = _voiceRequest
    private val _voiceReceipt = MutableStateFlow<VoiceReceipt?>(null)
    val voiceReceipt: StateFlow<VoiceReceipt?> = _voiceReceipt

    private val _toast = MutableStateFlow<String?>(null)
    /** One-shot message for the UI; consume by setting back to null. */
    val toast: StateFlow<String?> = _toast

    fun consumeToast() { _toast.value = null }

    val readerSettings: Flow<SettingsStore.ReaderSettings> = settings.readerSettings
    val ttsSettings: Flow<TtsSettings> = settings.ttsSettings
    val shelfSettings: Flow<SettingsStore.ShelfSettings> = settings.shelfSettings

    /** Books whose parse-time stats/cover were already written back this session, so [parsedBook] doesn't repeat the work on every call. */
    private val statsWritten = Collections.synchronizedSet(HashSet<String>())

    /** Parse (or fetch from the shared cache) a book's full text + chapters. */
    suspend fun parsedBook(book: Book): ParsedBook? {
        val parsed = BookTextCache.load(book, repo)
        if (parsed != null && statsWritten.add(book.id)) {
            viewModelScope.launch { writeBackStatsAndCover(book, parsed) }
        }
        return parsed
    }

    /** Persist chapter/char counts and, if not already saved, the extracted cover — runs in the background, never blocks the reader. */
    private suspend fun writeBackStatsAndCover(book: Book, parsed: ParsedBook) {
        runCatching {
            repo.updateBookStats(book.copy(
                title = parsed.title.ifBlank { book.title },
                author = parsed.author.ifBlank { book.author },
                description = parsed.description.ifBlank { book.description },
                language = parsed.language.ifBlank { book.language },
                chapterCount = parsed.chapters.size,
            ), parsed.text.length)
            val cover = parsed.coverBytes
            if (cover != null && !repo.coverFile(book.id).exists()) {
                repo.saveCover(book.id, cover)
            }
        }
    }

    /** Fraction of [bookId] read so far, from the repository's recorded char count. */
    fun progressFraction(bookId: String): Float =
        progressStore.fractionOf(bookId, repo.charCountOf(bookId))

    val covers = combine(books, repo.coverVersion) { library, _ ->
        withContext(Dispatchers.IO) {
            library.mapNotNull { book ->
                repo.coverFile(book.id).takeIf { it.isFile }?.let { book.id to it }
            }.toMap()
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    /** Force any coalesced progress write to disk now. Call on reader dispose. */
    fun flushProgress() {
        viewModelScope.launch { progressStore.flush() }
    }

    // ------------------------------------------------------------------ TTS
    private val _voices = MutableStateFlow<List<TtsVoice>>(emptyList())
    val voices: StateFlow<List<TtsVoice>> = _voices
    private var discoveringVoices = false
    private val previewMutex = Mutex()

    /** Kept alive between auditions so repeated taps don't re-init the engine. */
    private var previewEngine: TtsEngine? = null

    /** Recheck when returning from system voice-data installation. */
    fun discoverVoices() {
        if (discoveringVoices) return
        discoveringVoices = true
        viewModelScope.launch {
            try {
                _voices.value = discoverVoicesOnce()
            } finally {
                discoveringVoices = false
            }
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

    /**
     * Speak a short sample in [voiceId] so a voice can be auditioned before it
     * is cast as a character.
     *
     * Deliberately runs on a private engine instance rather than the reading
     * service's: picking voices is something users do *while* listening, and
     * hijacking the playing engine would cut the narration off mid-sentence.
     */
    fun previewVoice(voiceId: String) {
        viewModelScope.launch {
            previewMutex.withLock {
                val engine = previewEngine ?: TtsEngine(getApplication()).also { previewEngine = it }
                if (!engine.ready) {
                    val ok = kotlinx.coroutines.suspendCancellableCoroutine { cont ->
                        engine.onReady = { ready -> if (cont.isActive) cont.resume(ready) }
                        engine.init()
                    }
                    if (!ok) return@withLock
                }
                engine.preview(voiceId)
            }
        }
    }

    override fun onCleared() {
        runCatching { previewEngine?.shutdown() }
        previewEngine = null
        super.onCleared()
    }

    fun importUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            importMutex.withLock {
                var added = 0
                var existing = 0
                var failed = 0
                var lastTitle: String? = null
                var failure: String? = null
                try {
                    val resolver = getApplication<Application>().contentResolver
                    val selected = uris.distinct()
                    _importProgress.value = ImportProgress(0, selected.size)
                    val names = selected.associateWith { uri ->
                        queryDisplayName(resolver, uri) ?: uri.lastPathSegment?.substringAfterLast('/') ?: "未命名"
                    }
                    val (packs, files) = selected.partition { names.getValue(it).endsWith(".frvoice", true) }
                    val targets = linkedSetOf<String>()
                    for ((index, uri) in files.withIndex()) {
                        _importProgress.value = ImportProgress(index, selected.size)
                        try {
                            val (book, isNew) = importOne(uri, names.getValue(uri))
                            targets.add(book.id)
                            lastTitle = book.title
                            if (isNew) added++ else existing++
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            failed++
                            failure = e.localizedMessage
                        }
                    }
                    if (packs.isNotEmpty()) {
                        val only = targets.singleOrNull()?.let { repo.getBook(it) }
                        if (only != null && files.size == 1) {
                            attachPacks(only, packs)
                            return@withLock
                        }
                        _voiceRequest.value = VoiceRequest(packs, targets)
                    }
                    _toast.value = when {
                        files.isEmpty() -> null
                        files.size == 1 && added == 1 -> "已导入「$lastTitle」"
                        files.size == 1 && existing == 1 -> "这本书已在书架中"
                        files.size == 1 -> failure ?: "导入失败，请重新选择文件"
                        else -> listOfNotNull(
                            "已导入 ${added} 本",
                            "已在书架 ${existing} 本".takeIf { existing > 0 },
                            "失败 ${failed} 本".takeIf { failed > 0 },
                        ).joinToString(" · ")
                    }
                } finally {
                    _importProgress.value = null
                }
            }
        }
    }

    fun importIntent(intent: Intent?) {
        val uris = intent?.clipData?.let { clip ->
            (0 until clip.itemCount).map { clip.getItemAt(it).uri }
        } ?: listOfNotNull(intent?.data)
        if (uris.isNotEmpty()) importUris(uris)
    }

    fun chooseVoiceBook(book: Book?) {
        val request = _voiceRequest.value ?: return
        _voiceRequest.value = null
        if (book == null || book.isSample) return
        viewModelScope.launch {
            importMutex.withLock {
                try {
                    attachPacks(book, request.uris)
                } finally {
                    _importProgress.value = null
                }
            }
        }
    }

    private suspend fun attachPacks(book: Book, uris: List<Uri>) {
        _importProgress.value = ImportProgress(0, uris.size)
        try {
            val parsed = parsedBook(book) ?: error("没有可匹配的正文。扫描版 PDF 请在配音台识别后导入 TXT。")
            val result = StudioStore(getApplication()).installAll(uris, book, parsed) { index, total ->
                _importProgress.value = ImportProgress(index, total)
            }
            val first = result.chapters.minOrNull()
            if (first != null) {
                settings.rememberActors(book.id, result.actors)
                settings.preferInstalledAudio(book.id)
            }
            _voiceReceipt.value = VoiceReceipt(book, result.summary(), first, first?.let { parsed.chapters[it].charOffset })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _voiceReceipt.value = VoiceReceipt(book, if (e is IllegalStateException)
                e.message ?: "无法读取本书正文" else "无法完成配音导入，请检查书籍和可用空间。", null, null)
        }
    }

    fun closeVoiceReceipt(onListen: ((Book) -> Unit)? = null) {
        val result = _voiceReceipt.value ?: return
        _voiceReceipt.value = null
        if (onListen != null && result.chapter != null && result.offset != null) {
            viewModelScope.launch {
                progressStore.save(ReadingProgress(result.book.id, result.chapter, result.offset, System.currentTimeMillis()))
                onListen(result.book)
            }
        }
    }

    private suspend fun importOne(uri: Uri, displayName: String): Pair<Book, Boolean> {
        val resolver = getApplication<Application>().contentResolver
        require(!displayName.endsWith(".json", true)) { "章节脚本请在电脑配音台打开，手机导入 .frvoice 配音包。" }
        require(!displayName.endsWith(".frvoice", true)) { "请将配音包与书籍一起导入。" }
        val size = querySize(resolver, uri)
        val id = FileBookRepository.makeId(uri.toString(), size)

        // Persist read access to the picked document across restarts.
        runCatching {
            getApplication<Application>().contentResolver
                .takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        repo.getBook(id)?.let { return it to false }
        val readable = withContext(Dispatchers.IO) {
            resolver.openInputStream(uri)?.use { it.read() != -1 } == true
        }
        require(readable) { "无法读取「$displayName」，请检查文件是否为空或重新选择文件。" }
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
        return book to true
    }

    fun removeBook(book: Book) {
        viewModelScope.launch {
            repo.removeBook(book.id)
            settings.removeCast(book.id)
            withContext(Dispatchers.IO) { StudioStore(getApplication()).removeBook(book.id) }
            _toast.value = "已移除「${book.title}」"
        }
    }

    fun openDramaSample(onOpen: (Book) -> Unit) {
        viewModelScope.launch {
            val id = "fullreader-rain-scene"
            val sample = repo.getBook(id) ?: Book(
                id = id, title = "雨停之前", author = "FullReader", format = BookFormat.TXT,
                fileName = "雨停之前.txt", sourcePath = "asset://rain_scene.txt",
                sizeBytes = getApplication<Application>().assets.open("rain_scene.txt").use { it.available().toLong() },
                chapterCount = 1, isSample = true,
            ).also { repo.addBook(it) }
            books.first { library -> library.any { it.id == id } }
            onOpen(sample)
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

    fun updateTtsSettings(s: TtsSettings, bookId: String? = null) {
        viewModelScope.launch { settings.setTtsSettings(s, bookId) }
    }

    fun updateShelfSettings(s: SettingsStore.ShelfSettings) {
        viewModelScope.launch { settings.setShelfSettings(s) }
    }

    /**
     * Case-insensitive scan of [book]'s parsed text for [query], returning up
     * to [limit] hits with a short excerpt of surrounding context for each.
     */
    suspend fun searchBook(book: Book, query: String, limit: Int = 200): List<SearchHit> {
        if (query.isBlank()) return emptyList()
        val parsed = parsedBook(book) ?: return emptyList()
        return withContext(Dispatchers.Default) {
            val text = parsed.text
            val haystack = text.lowercase()
            val needle = query.lowercase()
            val hits = ArrayList<SearchHit>()
            var from = 0
            while (hits.size < limit) {
                val idx = haystack.indexOf(needle, from)
                if (idx < 0) break
                val start = (idx - SEARCH_CONTEXT_CHARS).coerceAtLeast(0)
                val end = (idx + needle.length + SEARCH_CONTEXT_CHARS).coerceAtMost(text.length)
                val chapterIndex = parsed.chapterAt(idx.toLong())
                hits.add(
                    SearchHit(
                        offset = idx,
                        chapterIndex = chapterIndex,
                        chapterTitle = parsed.chapters.getOrNull(chapterIndex)?.title.orEmpty(),
                        excerpt = text.substring(start, end),
                    )
                )
                from = idx + needle.length
            }
            hits
        }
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

    companion object {
        private const val SEARCH_CONTEXT_CHARS = 30
    }
}
