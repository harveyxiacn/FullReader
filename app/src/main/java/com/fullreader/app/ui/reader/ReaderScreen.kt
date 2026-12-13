package com.fullreader.app.ui.reader

import android.content.Context
import android.Manifest
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.FormatSize
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fullreader.app.data.books.Book
import com.fullreader.app.data.books.Bookmark
import com.fullreader.app.data.books.ReadingProgress
import com.fullreader.app.data.format.ParsedBook
import com.fullreader.app.tts.TtsCommands
import com.fullreader.app.tts.TtsSettings
import com.fullreader.app.tts.TtsStatus
import com.fullreader.app.tts.TtsStatusHolder
import com.fullreader.app.ui.MainViewModel
import com.fullreader.app.ui.SearchHit
import com.fullreader.app.ui.settings.SettingsStore
import com.fullreader.app.ui.theme.LocalReaderPalette
import com.fullreader.app.ui.theme.ReaderThemes
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Full-screen novel reader.
 *
 * The screen owns four things that have to stay in agreement, which is what
 * most of the code below is about:
 *
 *  1. **One text.** [DisplayText] is the chapter as drawn (paragraph indents
 *     materialised as real characters), and it maps back to book offsets. The
 *     paginator, the renderer, the reading-aloud highlight, bookmarks and saved
 *     progress all speak display offsets internally and convert at the edges,
 *     so none of them can drift apart.
 *  2. **Pagination off the main thread.** [Paginator] measures at the real page
 *     width — the previous implementation measured with an unbounded width, so a
 *     "page" held N paragraphs instead of N lines and most of the text was
 *     clipped away unseen.
 *  3. **A stable page box.** System bars are overlaid, never inset into the page
 *     area, so showing the toolbars cannot resize the page and silently
 *     invalidate the pagination.
 *  4. **Reading position as one absolute offset.** Chapter index is derived, not
 *     stored, so a re-parse that shifts chapter boundaries cannot lose the
 *     reader's place.
 */
@Composable
fun ReaderScreen(
    book: Book,
    viewModel: MainViewModel,
    onBack: () -> Unit,
    listenOnOpen: Boolean = false,
) {
    val context = LocalContext.current
    var requestedNotifications by rememberSaveable { mutableStateOf(false) }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val textMeasurer = rememberTextMeasurer()

    // ------------------------------------------------------------- settings
    val settings by viewModel.readerSettings
        .collectAsStateWithLifecycle(SettingsStore.ReaderSettings())
    val savedTtsSettings by remember(book.id) { viewModel.settings.ttsSettingsFor(book.id, defaultDramaMode = book.isSample) }
        .collectAsStateWithLifecycle(initialValue = null)
    val ttsSettings = savedTtsSettings ?: TtsSettings(dramaMode = book.isSample)
    val palette = remember(settings.theme) { ReaderThemes.of(settings.theme) }

    // -------------------------------------------------------------- content
    var parsed by remember { mutableStateOf<ParsedBook?>(null) }
    var parseFailed by remember { mutableStateOf(false) }
    var chapterIndex by remember { mutableIntStateOf(0) }
    /** Display-space offset to land on once the next layout is ready. */
    var resumeWithin by remember { mutableStateOf<Int?>(null) }
    /** Absolute book offset of the first character on screen. */
    var lastAbsOffset by remember { mutableStateOf<Long?>(null) }
    var reloadToken by remember { mutableIntStateOf(0) }
    var listenPending by rememberSaveable(book.id) { mutableStateOf(listenOnOpen) }

    LaunchedEffect(book.id, reloadToken) {
        parseFailed = false
        parsed = null
        val p = viewModel.parsedBook(book)
        if (p == null) {
            parseFailed = true
            return@LaunchedEffect
        }
        parsed = p
        val abs = resolveOffset(p, viewModel.progressStore.progressOf(book.id), listenPending)
        val ci = p.chapterAt(abs)
        chapterIndex = ci
        val ch = p.chapters.getOrNull(ci)
        resumeWithin = if (ch != null) (abs - ch.charOffset).toInt() else 0
    }

    // ------------------------------------------------------------------ TTS
    val ttsStatus by TtsStatusHolder.state.collectAsStateWithLifecycle()
    val bookStatus = ttsStatus?.takeIf { it.bookId == book.id }
    val ttsActive = bookStatus?.let { it.isPlaying || it.isPaused } == true
    var autoFollow by remember { mutableStateOf(true) }
    val voices by viewModel.voices.collectAsStateWithLifecycle()

    // ------------------------------------------------------------- bookmarks
    val allBookmarks by viewModel.bookmarkStore.all.collectAsStateWithLifecycle()
    val bookmarks = remember(allBookmarks, book.id) {
        allBookmarks.filter { it.bookId == book.id }.sortedBy { it.charOffset }
    }

    // ------------------------------------------------------------- ui state
    var controlsVisible by remember { mutableStateOf(false) }
    var showToc by remember { mutableStateOf(false) }
    var showReaderSettings by remember { mutableStateOf(false) }
    var showTtsPanel by rememberSaveable(book.id) { mutableStateOf(listenOnOpen || ttsActive) }
    var showSearch by remember { mutableStateOf(false) }

    if (showTtsPanel) {
        androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
            viewModel.discoverVoices()
        }
    }

    // --------------------------------------------------------- window flags
    KeepScreenOn(settings.keepScreenOn)
    ReaderBrightness(settings.brightness)
    ImmersiveReading(settings.fullscreen && !controlsVisible)
    SystemBarIcons(darkPage = palette.isDark)

    // ------------------------------------------------------------- derived
    val chapters = parsed?.chapters.orEmpty()
    val chapter = chapters.getOrNull(chapterIndex)
    val chapterStart = chapter?.charOffset ?: 0L
    val studio = rememberStudioFiles(
        book, parsed, if (ttsActive) bookStatus!!.chapterIndex else chapterIndex, viewModel.settings,
    ) { index ->
        if (index != chapterIndex) {
            chapterIndex = index
            resumeWithin = 0
        }
        viewModel.updateTtsSettings(ttsSettings.copy(dramaMode = true, preferRecording = true), book.id)
    }
    val chapterLength = chapter?.charLength ?: parsed?.text?.length ?: 0
    val chapterSource = remember(parsed, chapterIndex) {
        val text = parsed?.text ?: return@remember ""
        if (text.isEmpty()) "" else {
            val from = chapterStart.toInt().coerceIn(0, text.length)
            val to = (chapterStart + chapterLength).toInt().coerceIn(from, text.length)
            text.substring(from, to)
        }
    }
    val display = remember(chapterSource, settings.firstLineIndent) {
        DisplayText.of(chapterSource, settings.firstLineIndent)
    }
    val chapterTitle = chapter?.title?.takeIf { it.isNotBlank() }
        ?: if (chapters.isEmpty()) book.title else "第 ${chapterIndex + 1} 章"

    val textStyle = remember(settings) {
        TextStyle(
            fontSize = settings.fontSize.sp,
            lineHeight = (settings.fontSize * settings.lineHeight).sp,
            fontFamily = when (settings.fontFamily) {
                "sans" -> FontFamily.SansSerif
                "system" -> FontFamily.Default
                else -> FontFamily.Serif
            },
            fontWeight = if (settings.bold) FontWeight.SemiBold else FontWeight.Normal,
        )
    }

    CompositionLocalProvider(LocalReaderPalette provides palette) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.background),
        ) {
            // The page box deliberately takes the whole window and applies no
            // window insets: toolbars are drawn over it. If the page resized
            // when the system bars appeared, every toolbar toggle would throw
            // away the pagination and re-measure the chapter.
            val padH = settings.marginH.dp
            val padV = settings.marginV.dp
            val widthPx = with(density) { (maxWidth - padH * 2).roundToPx() }
            val heightPx = with(density) { (maxHeight - padV * 2).roundToPx() }
            val paragraphGapPx = with(density) {
                (settings.fontSize * settings.paragraphSpacing).sp.toPx()
            }
            val paragraphGap = with(density) { paragraphGapPx.toDp() }

            // ------------------------------------------------------ layout
            val key = LayoutKey(
                chapterIndex, widthPx, heightPx,
                settings.fontSize, settings.lineHeight, settings.fontFamily,
                settings.bold, settings.paragraphSpacing, settings.firstLineIndent,
            )
            // The layout carries the key it was measured for, so a page index can
            // never be applied to a layout built for different settings — during
            // the frames between a font-size change and the new pagination
            // landing, `usableLayout` is simply null.
            var measured by remember { mutableStateOf<Pair<LayoutKey, PageLayout>?>(null) }
            LaunchedEffect(key, display) {
                // Dropping the old layout first is what makes a settings change
                // show "正在排版…" instead of a page of text laid out for the
                // previous font size. Re-keying also cancels an in-flight
                // pagination, so rapid font-size taps never queue up work.
                measured = null
                measured = key to if (widthPx <= 0 || heightPx <= 0 || display.text.isEmpty()) {
                    PageLayout(IntArray(0), 0)
                } else {
                    Paginator.paginate(
                        textMeasurer,
                        display.text,
                        Paginator.Params(
                            widthPx = widthPx,
                            heightPx = heightPx,
                            style = textStyle,
                            paragraphSpacingPx = paragraphGapPx,
                        ),
                    )
                }
            }
            val usableLayout = measured?.takeIf { it.first == key }?.second
            val pageCount = usableLayout?.pageCount ?: 0

            var page by remember { mutableIntStateOf(0) }

            // "Replay from the beginning" applies only while still at the
            // end. Selecting another page, including by importing a chapter
            // recording, is an explicit new starting point.
            LaunchedEffect(bookStatus?.isFinished, chapterIndex, page, usableLayout, resumeWithin) {
                if (bookStatus?.isFinished != true || usableLayout == null || resumeWithin != null) return@LaunchedEffect
                if (chapterIndex != bookStatus.chapterIndex ||
                    usableLayout.pageForOffset(display.toDisplay((bookStatus.offset - chapterStart).toInt())) != page) {
                    TtsStatusHolder.consumeFinished(bookStatus)
                }
            }

            // ---------------------------------------------------- actions
            // minSdk is 26, so the foreground-service start path is the only one.
            fun send(intent: android.content.Intent) = context.startService(intent)

            fun ttsCommand(action: String) = send(TtsCommands.serviceIntent(context, action))

            // The shared position may be a sentence halfway down this page.
            // Preserve it until the reader deliberately moves to a different page.
            fun savedPositionOnPage(): Long? {
                val saved = viewModel.progressStore.progressOf(book.id)?.charOffset ?: return null
                if (saved !in chapterStart until chapterStart + chapterLength) return null
                val layout = usableLayout ?: return saved
                val within = display.toDisplay((saved - chapterStart).toInt())
                return saved.takeIf { layout.pageForOffset(within) == page }
            }

            fun startTts(explicitOffset: Long? = null) {
                if (parsed?.text.isNullOrBlank()) return
                if (Build.VERSION.SDK_INT >= 33 && !requestedNotifications &&
                    context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    requestedNotifications = true
                    notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                val start = explicitOffset ?: if (bookStatus?.isFinished == true && bookStatus.chapterIndex == chapterIndex) 0L
                    else savedPositionOnPage() ?: lastAbsOffset?.takeIf { it in chapterStart until chapterStart + chapterLength }
                        ?: chapterStart
                context.startForegroundService(TtsCommands.startIntent(context, book.id, book.title, start, ttsSettings))
            }

            fun ttsPlayPause() {
                val st = ttsStatus
                when {
                    st == null || st.bookId != book.id || st.isFinished || st.chapterStopped || st.error != null -> startTts()
                    st.isPaused -> ttsCommand(TtsCommands.ACTION_RESUME)
                    else -> ttsCommand(TtsCommands.ACTION_PAUSE)
                }
            }

            // Consume the explicit shelf play gesture once. Wait for both the
            // actual saved voice settings and the page containing the cursor.
            LaunchedEffect(listenPending, savedTtsSettings, usableLayout, resumeWithin, showTtsPanel) {
                if (!listenPending) return@LaunchedEffect
                if (!showTtsPanel) {
                    listenPending = false
                    return@LaunchedEffect
                }
                if (savedTtsSettings == null || parsed == null || pageCount == 0 || resumeWithin != null) return@LaunchedEffect
                listenPending = false
                if (bookStatus?.isPlaying != true && bookStatus?.preparing != true) ttsPlayPause()
            }

            fun goToChapter(index: Int, landOnLastPage: Boolean = false) {
                val target = index.coerceIn(0, chapters.lastIndex.coerceAtLeast(0))
                if (chapters.isEmpty()) return
                chapterIndex = target
                resumeWithin = if (landOnLastPage) Int.MAX_VALUE else 0
            }

            fun prevChapter() { if (chapterIndex > 0) goToChapter(chapterIndex - 1, landOnLastPage = true) }
            fun nextChapter() { if (chapterIndex < chapters.size - 1) goToChapter(chapterIndex + 1) }

            /** Jump to an absolute book offset, switching chapters if needed. */
            fun jumpTo(absOffset: Long) {
                val pb = parsed ?: return
                val ci = pb.chapterAt(absOffset)
                val ch = pb.chapters.getOrNull(ci)
                val within = if (ch != null) (absOffset - ch.charOffset).toInt() else absOffset.toInt()
                if (ci != chapterIndex) {
                    chapterIndex = ci
                    resumeWithin = within
                } else {
                    val l = usableLayout
                    if (l != null) page = l.pageForOffset(display.toDisplay(within))
                    else resumeWithin = within
                }
            }

            fun toggleBookmark() {
                val abs = lastAbsOffset ?: return
                val l = usableLayout ?: return
                val existing = bookmarks.firstOrNull { kotlin.math.abs(it.charOffset - abs) < 4 }
                scope.launch {
                    if (existing != null) {
                        viewModel.bookmarkStore.remove(existing.id)
                    } else {
                        val excerpt = l.pageText(display.text, page).trim()
                            .take(30).ifBlank { chapterTitle }
                        viewModel.bookmarkStore.add(book.id, chapterIndex, abs, excerpt)
                    }
                }
            }

            // ------------------------------------------------ jump / follow
            LaunchedEffect(usableLayout, resumeWithin) {
                val l = usableLayout ?: return@LaunchedEffect
                val within = resumeWithin ?: return@LaunchedEffect
                resumeWithin = null
                page = if (within == Int.MAX_VALUE) {
                    (l.pageCount - 1).coerceAtLeast(0)
                } else {
                    l.pageForOffset(display.toDisplay(within))
                        .coerceIn(0, (l.pageCount - 1).coerceAtLeast(0))
                }
            }

            // Persist position whenever the visible page settles.
            LaunchedEffect(page, usableLayout, chapterIndex, resumeWithin) {
                val l = usableLayout ?: return@LaunchedEffect
                if (l.pageCount == 0 || resumeWithin != null) return@LaunchedEffect
                val sourceWithin = display.toSource(l.startOfPage(page))
                val abs = chapterStart + sourceWithin
                lastAbsOffset = abs
                if (!ttsActive) {
                    val previous = viewModel.progressStore.progressOf(book.id)?.charOffset
                    val stillFinished = previous == parsed?.text?.length?.toLong() &&
                        chapterIndex == chapters.lastIndex && page == l.pageCount - 1
                    if (!stillFinished) viewModel.saveProgress(book.id, chapterIndex, savedPositionOnPage() ?: abs)
                }
            }
            DisposableEffect(Unit) {
                onDispose {
                    viewModel.flushProgress()
                }
            }

            // Push live TTS setting changes into a running session instead of
            // requiring the user to stop and restart to hear a speed change.
            LaunchedEffect(savedTtsSettings, ttsActive) {
                if (ttsActive && savedTtsSettings != null) send(TtsCommands.updateIntent(context, ttsSettings))
            }

            LaunchedEffect(bookStatus?.chapterStopped, parsed) {
                if (parsed != null && bookStatus?.chapterStopped == true) {
                    if (autoFollow) jumpTo(bookStatus.offset)
                    TtsStatusHolder.consumeChapterStop(bookStatus)
                }
            }

            // Follow the narrator: switch chapter and turn pages as it reads.
            LaunchedEffect(ttsStatus?.offset, usableLayout, autoFollow, ttsActive) {
                val st = ttsStatus ?: return@LaunchedEffect
                if (st.bookId != book.id || !autoFollow || !ttsActive) return@LaunchedEffect
                val pb = parsed ?: return@LaunchedEffect
                val ci = pb.chapterAt(st.offset)
                if (ci != chapterIndex) {
                    val ch = pb.chapters.getOrNull(ci)
                    resumeWithin = if (ch != null) (st.offset - ch.charOffset).toInt() else 0
                    chapterIndex = ci
                    return@LaunchedEffect
                }
                val l = usableLayout ?: return@LaunchedEffect
                val target = l.pageForOffset(display.toDisplay((st.offset - chapterStart).toInt()))
                if (target in 0 until l.pageCount && target != page) page = target
            }

            VolumeKeyPageTurn(settings.volumeKeyTurn && !controlsVisible) { forward ->
                if (forward) {
                    if (page < pageCount - 1) page++ else nextChapter()
                } else {
                    if (page > 0) page-- else prevChapter()
                }
                true
            }

            // --------------------------------------------------------- body
            when {
                parseFailed -> ParseFailure(
                    title = book.title,
                    onRetry = { reloadToken++ },
                    onBack = onBack,
                )

                parsed == null -> ReaderPlaceholder("正在解析…")

                parsed?.text?.isBlank() == true -> ParseFailure(
                    title = book.title,
                    message = if (book.format == com.fullreader.app.data.books.BookFormat.PDF)
                        "未提取到文字。扫描版 PDF 需要先用 OCR 识别文字才能阅读和朗读。"
                    else "书中没有可阅读的文字，请检查文件内容。",
                    onRetry = { reloadToken++ },
                    onBack = onBack,
                )
                usableLayout == null -> ReaderPlaceholder("正在排版…")

                pageCount == 0 -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("本章没有可显示的内容", color = palette.subdued)
                }

                else -> {
                    val renderPage: @Composable (Int) -> Unit = { index ->
                        PageContent(
                            display = display,
                            layout = usableLayout,
                            page = index,
                            style = textStyle,
                            color = palette.onBackground,
                            paragraphGap = paragraphGap,
                            highlight = ttsHighlightRange(
                                status = ttsStatus,
                                bookId = book.id,
                                chapterStart = chapterStart,
                                display = display,
                                active = ttsActive,
                            ),
                            highlightColor = palette.accent.copy(alpha = 0.22f),
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = padH, vertical = padV),
                        )
                    }

                    if (settings.pageMode == "scroll") {
                        ScrollReader(
                            pageCount = pageCount,
                            currentPage = page,
                            onPageChange = { page = it },
                            onTapCenter = { controlsVisible = !controlsVisible },
                            modifier = Modifier.fillMaxSize(),
                            content = renderPage,
                        )
                    } else {
                        PageTurnPager(
                            pageCount = pageCount,
                            currentPage = page,
                            onPageChange = { page = it },
                            style = PageTurnStyle.of(settings.pageMode),
                            pageBackground = palette.background,
                            modifier = Modifier.fillMaxSize(),
                            onTapCenter = { controlsVisible = !controlsVisible },
                            onBeyondFirst = ::prevChapter,
                            onBeyondLast = ::nextChapter,
                            content = renderPage,
                        )
                    }
                }
            }

            // Left-edge vertical drag adjusts brightness. It only claims the
            // gesture once the finger has actually moved vertically, so a plain
            // tap still falls through to the pager's previous-page zone.
            BrightnessEdge(
                brightness = settings.brightness,
                onChange = { viewModel.updateReaderSettings(settings.copy(brightness = it)) },
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .fillMaxHeight()
                    .width(28.dp),
            )

            // ------------------------------------------------------- footer
            if (settings.showFooter && !controlsVisible && usableLayout != null && pageCount > 0) {
                ReaderFooter(
                    chapterTitle = chapterTitle,
                    page = page,
                    pageCount = pageCount,
                    percent = bookPercent(parsed, chapterStart, display, usableLayout, page),
                    color = palette.subdued,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = padH, vertical = 6.dp),
                )
            }

            // ----------------------------------------------------- top bar
            AnimatedVisibility(
                visible = controlsVisible,
                enter = slideInVertically { -it } + fadeIn(),
                exit = slideOutVertically { -it } + fadeOut(),
                modifier = Modifier.align(Alignment.TopCenter),
            ) {
                TopReaderBar(
                    title = chapterTitle,
                    bg = palette.barSurface,
                    fg = palette.onBackground,
                    hasBookmark = bookmarks.any {
                        lastAbsOffset != null && kotlin.math.abs(it.charOffset - lastAbsOffset!!) < 4
                    },
                    onBack = onBack,
                    onBookmark = ::toggleBookmark,
                    onSearch = { showSearch = true },
                    onToc = { showToc = true },
                    onReaderSettings = { showReaderSettings = true },
                    onTtsPanel = { if (parsed?.text?.isNotBlank() == true) showTtsPanel = true },
                )
            }

            // ------------------------------------------------- bottom bars
            Column(modifier = Modifier.align(Alignment.BottomCenter)) {
                AnimatedVisibility(visible = ttsActive) {
                    TtsMiniBar(
                        status = ttsStatus ?: TtsStatus(bookId = book.id),
                        onPlayPause = ::ttsPlayPause,
                        onStop = { ttsCommand(TtsCommands.ACTION_STOP) },
                        onExpand = { showTtsPanel = true },
                        modifier = Modifier.background(palette.barSurface),
                    )
                }
                AnimatedVisibility(
                    visible = controlsVisible,
                    enter = slideInVertically { it } + fadeIn(),
                    exit = slideOutVertically { it } + fadeOut(),
                ) {
                    BottomReaderBar(
                        currentPage = page,
                        pageCount = pageCount,
                        chapterTitle = chapterTitle,
                        onSeek = { page = it.coerceIn(0, (pageCount - 1).coerceAtLeast(0)) },
                        onPrevChapter = ::prevChapter,
                        onNextChapter = ::nextChapter,
                        onOpenToc = { showToc = true },
                        bg = palette.barSurface,
                        fg = palette.onBackground,
                        accent = palette.accent,
                    )
                }
            }

            // ------------------------------------------------------ sheets
            if (showToc) {
                TocSheet(
                    chapters = chapters,
                    recorded = studio.recorded,
                    currentIndex = chapterIndex,
                    bookmarks = bookmarks,
                    onPickChapter = { index -> goToChapter(index); showToc = false },
                    onPickBookmark = { mark -> jumpTo(mark.charOffset); showToc = false },
                    onRemoveBookmark = { mark -> scope.launch { viewModel.bookmarkStore.remove(mark.id) } },
                    onDismiss = { showToc = false },
                )
            }
            if (showReaderSettings) {
                ReaderSettingsSheet(
                    settings = settings,
                    onChange = { viewModel.updateReaderSettings(it) },
                    onDismiss = { showReaderSettings = false },
                )
            }
            if (showTtsPanel && parsed?.text?.isNotBlank() == true) {
                val covers by viewModel.covers.collectAsStateWithLifecycle()
                TtsPanelSheet(
                    book = book,
                    bookText = parsed?.text.orEmpty(),
                    visibleChapter = chapterIndex,
                    cover = covers[book.id],
                    settings = ttsSettings,
                    studio = studio,
                    onSeekTrack = {
                        send(TtsCommands.serviceIntent(context, TtsCommands.ACTION_SEEK_TRACK)
                            .putExtra(TtsCommands.EXTRA_TRACK_MS, it))
                    },
                    onListenChapter = { index ->
                        chapters.getOrNull(index)?.let { target ->
                            jumpTo(target.charOffset)
                            startTts(target.charOffset)
                        }
                    },
                    status = bookStatus ?: TtsStatus(title = book.title),
                    voices = voices,
                    autoFollow = autoFollow,
                    onChange = { viewModel.updateTtsSettings(it, book.id) },
                    onAutoFollow = { autoFollow = it },
                    onPlayPause = ::ttsPlayPause,
                    onStop = { ttsCommand(TtsCommands.ACTION_STOP) },
                    onSkipBack = { ttsCommand(TtsCommands.ACTION_SKIP_BACK) },
                    onSkipNext = { ttsCommand(TtsCommands.ACTION_SKIP_FORWARD) },
                    onPrevChapter = { ttsCommand(TtsCommands.ACTION_PREV_CHAPTER) },
                    onNextChapter = { ttsCommand(TtsCommands.ACTION_NEXT_CHAPTER) },
                    onSleepTimer = { minutes -> send(TtsCommands.sleepTimerIntent(context, minutes)) },
                    onPreviewVoice = { voiceId -> viewModel.previewVoice(voiceId) },
                    onDismiss = { showTtsPanel = false },
                )
            }
            if (showSearch) {
                BookSearch(
                    book = book,
                    viewModel = viewModel,
                    onPick = { hit -> jumpTo(hit.offset.toLong()); showSearch = false },
                    onDismiss = { showSearch = false },
                )
            }
        }
    }
}

// --------------------------------------------------------------------------
// Page rendering
// --------------------------------------------------------------------------

/**
 * Identity of a pagination run. Any change here invalidates the layout, so the
 * reader can never index a stale page table with a fresh page number.
 */
private data class LayoutKey(
    val chapter: Int,
    val width: Int,
    val height: Int,
    val fontSize: Int,
    val lineHeight: Float,
    val fontFamily: String,
    val bold: Boolean,
    val paragraphSpacing: Float,
    val indent: Boolean,
)

/**
 * Draws one page as a column of paragraphs.
 *
 * Paragraphs are separate [Text]s rather than one block because Compose has no
 * inter-paragraph spacing: a gap between paragraphs can only be a real gap
 * between two laid-out blocks. [Paginator] budgets the identical gap after
 * every paragraph-ending line, so what is measured is what is drawn.
 */
@Composable
private fun PageContent(
    display: DisplayText,
    layout: PageLayout,
    page: Int,
    style: TextStyle,
    color: Color,
    paragraphGap: androidx.compose.ui.unit.Dp,
    highlight: IntRange?,
    highlightColor: Color,
    modifier: Modifier = Modifier,
) {
    val start = layout.startOfPage(page)
    val end = layout.endOfPage(page)
    val fragments = remember(display, page, start, end) {
        splitParagraphs(display.text, start, end)
    }
    Column(modifier = modifier) {
        fragments.forEach { fragment ->
            Text(
                text = annotatedFragment(display.text, fragment, highlight, highlightColor),
                style = style,
                color = color,
            )
            if (fragment.endsWithBreak) Spacer(Modifier.height(paragraphGap))
        }
    }
}

/** A paragraph slice of a page: `[from, to)` plus whether it ends a paragraph. */
private data class Fragment(val from: Int, val to: Int, val endsWithBreak: Boolean)

/**
 * Cut `[from, to)` at newlines. The newline itself is dropped from the drawn
 * range — Compose would otherwise render it as an extra blank line, which the
 * paginator did not budget for.
 */
private fun splitParagraphs(text: String, from: Int, to: Int): List<Fragment> {
    if (to <= from) return emptyList()
    val out = ArrayList<Fragment>()
    var i = from
    while (i < to) {
        val nl = text.indexOf('\n', i)
        if (nl < 0 || nl >= to) {
            out.add(Fragment(i, to, endsWithBreak = false))
            break
        }
        out.add(Fragment(i, nl, endsWithBreak = true))
        i = nl + 1
    }
    return out
}

/** The fragment's text, with the sentence being read aloud tinted. */
private fun annotatedFragment(
    text: String,
    fragment: Fragment,
    highlight: IntRange?,
    highlightColor: Color,
): AnnotatedString {
    val body = text.substring(fragment.from.coerceIn(0, text.length), fragment.to.coerceIn(0, text.length))
    if (highlight == null) return AnnotatedString(body)
    val from = maxOf(highlight.first, fragment.from)
    val to = minOf(highlight.last + 1, fragment.to)
    if (from >= to) return AnnotatedString(body)
    return buildAnnotatedString {
        append(body)
        addStyle(
            SpanStyle(background = highlightColor),
            from - fragment.from,
            to - fragment.from,
        )
    }
}

/**
 * Display-space range of the sentence currently being spoken, or null when
 * nothing is being read from this book. This is the karaoke follow-along: the
 * reader could previously only turn pages for the narrator, never show which
 * words were being said.
 */
private fun ttsHighlightRange(
    status: TtsStatus?,
    bookId: String,
    chapterStart: Long,
    display: DisplayText,
    active: Boolean,
): IntRange? {
    if (!active || status == null || status.bookId != bookId || !status.isPlaying) return null
    if (status.offsetEnd <= status.offset) return null
    val from = display.toDisplay((status.offset - chapterStart).toInt())
    val to = display.toDisplay((status.offsetEnd - chapterStart).toInt())
    if (to <= from) return null
    return from until to
}

/** Fraction of the whole book that has been read, for the footer. */
private fun bookPercent(
    parsed: ParsedBook?,
    chapterStart: Long,
    display: DisplayText,
    layout: PageLayout,
    page: Int,
): Float {
    val total = parsed?.text?.length ?: return 0f
    if (total <= 0) return 0f
    val abs = chapterStart + display.toSource(layout.startOfPage(page))
    return (abs.toFloat() / total).coerceIn(0f, 1f)
}

/**
 * Absolute reading offset to resume at.
 *
 * Progress is stored as an absolute book offset; the chapter index in the
 * record is only a hint, so a re-parse that moved chapter boundaries degrades
 * to "start of the nearest chapter" instead of losing the position entirely.
 */
internal fun resolveOffset(parsed: ParsedBook, progress: ReadingProgress?, listenNow: Boolean = false): Long {
    if (progress == null) return 0L
    if (listenNow && progress.charOffset >= parsed.text.length) return 0L
    val maxOffset = maxOf(0L, parsed.text.length.toLong() - 1)
    val p = progress.charOffset.coerceIn(0L, maxOffset)
    val chapters = parsed.chapters
    if (chapters.isEmpty()) return p
    val ci = parsed.chapterAt(p)
    val ch = chapters[ci]
    return if (p in ch.charOffset..(ch.charOffset + ch.charLength)) {
        p
    } else {
        chapters[progress.chapterIndex.coerceIn(0, chapters.size - 1)].charOffset
    }
}

// --------------------------------------------------------------------------
// Chrome
// --------------------------------------------------------------------------

@Composable
private fun ReaderPlaceholder(message: String) {
    val palette = LocalReaderPalette.current
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(color = palette.accent)
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = palette.onBackground.copy(alpha = 0.7f),
                modifier = Modifier.padding(top = 12.dp),
            )
        }
    }
}

/**
 * Shown when parsing fails. The reader previously spun a progress indicator
 * forever in this case, giving the user nothing to act on.
 */
@Composable
private fun ParseFailure(
    title: String, onRetry: () -> Unit, onBack: () -> Unit,
    message: String = "文件可能已被移动、删除，或格式不受支持。",
) {
    val palette = LocalReaderPalette.current
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "无法打开「$title」",
                style = MaterialTheme.typography.titleMedium,
                color = palette.onBackground,
                textAlign = TextAlign.Center,
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = palette.subdued,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 8.dp),
            )
            Row(modifier = Modifier.padding(top = 16.dp)) {
                TextButton(onClick = onBack) { Text("返回书架") }
                TextButton(onClick = onRetry) { Text("重试") }
            }
        }
    }
}

/**
 * The always-on status strip along the bottom of the page: chapter, page
 * position, percent read, clock and battery — the things a reader wants to
 * glance at without breaking immersion by summoning the system bars.
 */
@Composable
private fun ReaderFooter(
    chapterTitle: String,
    page: Int,
    pageCount: Int,
    percent: Float,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val clock by produceState("") {
        val format = SimpleDateFormat("HH:mm", Locale.getDefault())
        while (isActive) {
            value = format.format(Date())
            delay(20_000)
        }
    }
    val battery by produceState(-1) {
        val manager = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        while (isActive) {
            value = manager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
            delay(60_000)
        }
    }
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = chapterTitle,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = buildString {
                append("${page + 1}/$pageCount")
                append("  ")
                append("${(percent * 100).toInt()}%")
                if (battery in 0..100) append("  $battery%")
                if (clock.isNotEmpty()) append("  $clock")
            },
            style = MaterialTheme.typography.labelSmall,
            color = color,
        )
    }
}

/**
 * A narrow strip down the left edge where a vertical drag sets brightness.
 *
 * It uses [detectVerticalDragGestures], which only claims the pointer after the
 * vertical touch slop is crossed, so taps in this strip still reach the pager
 * underneath and turn the page back.
 */
@Composable
private fun BrightnessEdge(
    brightness: Float,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    var live by remember(brightness) { mutableFloatStateOf(brightness) }
    Box(
        modifier = modifier.pointerInput(Unit) {
            detectVerticalDragGestures(
                onDragEnd = { onChange(live) },
            ) { change, dragAmount ->
                change.consume()
                val base = if (live < 0f) 0.5f else live
                live = (base - dragAmount / size.height).coerceIn(0.02f, 1f)
                onChange(live)
            }
        },
    )
}

@Composable
private fun TopReaderBar(
    title: String,
    bg: Color,
    fg: Color,
    hasBookmark: Boolean,
    onBack: () -> Unit,
    onBookmark: () -> Unit,
    onSearch: () -> Unit,
    onToc: () -> Unit,
    onReaderSettings: () -> Unit,
    onTtsPanel: () -> Unit,
) {
    Surface(color = bg, shadowElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
        CompositionLocalProvider(LocalContentColor provides fg) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .height(56.dp)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回书架")
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = fg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onBookmark) {
                    Icon(
                        if (hasBookmark) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                        contentDescription = if (hasBookmark) "取消书签" else "添加书签",
                    )
                }
                IconButton(onClick = onSearch) {
                    Icon(Icons.Filled.Search, contentDescription = "全文搜索")
                }
                IconButton(onClick = onToc) {
                    Icon(Icons.AutoMirrored.Filled.List, contentDescription = "目录与书签")
                }
                IconButton(onClick = onReaderSettings) {
                    Icon(Icons.Filled.FormatSize, contentDescription = "阅读设置")
                }
                IconButton(onClick = onTtsPanel) {
                    Icon(Icons.Filled.RecordVoiceOver, contentDescription = "朗读")
                }
            }
        }
    }
}

@Composable
private fun BottomReaderBar(
    currentPage: Int,
    pageCount: Int,
    chapterTitle: String,
    onSeek: (Int) -> Unit,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onOpenToc: () -> Unit,
    bg: Color,
    fg: Color,
    accent: Color,
) {
    Surface(color = bg, shadowElevation = 6.dp, modifier = Modifier.fillMaxWidth()) {
        CompositionLocalProvider(LocalContentColor provides fg) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                val lastIndex = (pageCount - 1).coerceAtLeast(0)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "${currentPage + 1}",
                        style = MaterialTheme.typography.labelMedium,
                        color = fg,
                    )
                    Slider(
                        value = currentPage.coerceIn(0, lastIndex).toFloat(),
                        onValueChange = { onSeek(it.toInt()) },
                        valueRange = 0f..lastIndex.toFloat().coerceAtLeast(1f),
                        colors = SliderDefaults.colors(
                            thumbColor = accent,
                            activeTrackColor = accent,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 8.dp),
                    )
                    Text(
                        text = "/ $pageCount",
                        style = MaterialTheme.typography.labelMedium,
                        color = fg,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onPrevChapter) {
                        Icon(Icons.Filled.SkipPrevious, contentDescription = "上一章")
                    }
                    Text(
                        text = chapterTitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = fg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .weight(1f)
                            .clickable(onClick = onOpenToc)
                            .padding(vertical = 8.dp),
                    )
                    IconButton(onClick = onNextChapter) {
                        Icon(Icons.Filled.SkipNext, contentDescription = "下一章")
                    }
                }
            }
        }
    }
}

/** Hosts the search sheet and runs the query against the open book. */
@Composable
private fun BookSearch(
    book: Book,
    viewModel: MainViewModel,
    onPick: (SearchHit) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<SearchHit>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }

    LaunchedEffect(query) {
        if (query.isBlank()) {
            results = emptyList()
            searching = false
            return@LaunchedEffect
        }
        searching = true
        delay(280)   // debounce: a long book is scanned on every keystroke otherwise
        results = viewModel.searchBook(book, query)
        searching = false
    }

    SearchSheet(
        query = query,
        onQueryChange = { query = it },
        results = results,
        searching = searching,
        onPickResult = onPick,
        onDismiss = onDismiss,
    )
}
