package com.fullreader.app.ui.reader

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.FormatSize
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fullreader.app.data.books.Book
import com.fullreader.app.data.books.BookChapter
import com.fullreader.app.data.books.Bookmark
import com.fullreader.app.data.books.ReadingProgress
import com.fullreader.app.data.format.ParsedBook
import com.fullreader.app.tts.TtsCommands
import com.fullreader.app.tts.TtsSettings
import com.fullreader.app.tts.TtsStatus
import com.fullreader.app.tts.TtsStatusHolder
import com.fullreader.app.ui.MainViewModel
import com.fullreader.app.ui.settings.SettingsStore
import com.fullreader.app.ui.theme.ReaderBlack
import com.fullreader.app.ui.theme.ReaderDarkGray
import com.fullreader.app.ui.theme.ReaderGreen
import com.fullreader.app.ui.theme.ReaderOnBlack
import com.fullreader.app.ui.theme.ReaderOnGreen
import com.fullreader.app.ui.theme.ReaderOnPaper
import com.fullreader.app.ui.theme.ReaderOnSepia
import com.fullreader.app.ui.theme.ReaderPaper
import com.fullreader.app.ui.theme.ReaderSepia
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

private const val PAD_H = 20
private const val PAD_V = 24

/** Full-screen novel reader: paginated text, TOC / settings sheets, TTS controls. */
@Composable
fun ReaderScreen(
    book: Book,
    viewModel: MainViewModel,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val textMeasurer = rememberTextMeasurer()

    // ------------------------------------------------------------- settings
    var settings by remember { mutableStateOf(SettingsStore.ReaderSettings()) }
    var ttsSettings by remember { mutableStateOf(TtsSettings()) }
    LaunchedEffect(Unit) { viewModel.readerSettings.collect { settings = it } }
    LaunchedEffect(Unit) { viewModel.ttsSettings.collect { ttsSettings = it } }

    // -------------------------------------------------------------- content
    var parsed by remember { mutableStateOf<ParsedBook?>(null) }
    var chapterIndex by remember { mutableStateOf(0) }
    var resumeWithin by remember { mutableStateOf<Int?>(null) }   // target page within chapter
    var lastAbsOffset by remember { mutableStateOf<Long?>(null) }

    LaunchedEffect(book.id) {
        val p = viewModel.parsedBook(book)
        parsed = p
        if (p != null) {
            val progress = viewModel.progressStore.progressOf(book.id)
            val abs = resolveOffset(p, progress)
            val ci = p.chapterAt(abs)
            chapterIndex = ci
            val ch = p.chapters.getOrNull(ci)
            resumeWithin = if (ch != null) (abs - ch.charOffset).toInt() else 0
        }
    }

    // ---------------------------------------------------------------- TTS
    val ttsStatus by TtsStatusHolder.state.collectAsStateWithLifecycle()
    val ttsActive = ttsStatus?.bookId == book.id
    var autoFollow by remember { mutableStateOf(true) }
    val voices by viewModel.voices.collectAsStateWithLifecycle()

    // ------------------------------------------------------------- bookmarks
    val allBookmarks by viewModel.bookmarkStore.all.collectAsStateWithLifecycle()
    val bookmarks = remember(allBookmarks) { allBookmarks.filter { it.bookId == book.id } }

    // ------------------------------------------------------------- ui state
    var controlsVisible by remember { mutableStateOf(false) }
    var showToc by remember { mutableStateOf(false) }
    var showReaderSettings by remember { mutableStateOf(false) }
    var showTtsPanel by remember { mutableStateOf(false) }

    LaunchedEffect(showTtsPanel) { if (showTtsPanel) viewModel.discoverVoices() }

    // ------------------------------------------------------------- derived
    val chapters = parsed?.chapters.orEmpty()
    val chapterStart = chapters.getOrNull(chapterIndex)?.charOffset ?: 0L
    val chapterLength = chapters.getOrNull(chapterIndex)?.charLength ?: parsed?.text?.length ?: 0
    val chapterText = parsed?.text?.let {
        if (it.isNotEmpty()) it.substring(chapterStart.toInt(), (chapterStart + chapterLength).toInt()) else ""
    }
    val chapterTitle = chapters.getOrNull(chapterIndex)?.title?.takeIf { it.isNotBlank() }
        ?: if (chapters.isEmpty()) book.title else "第 ${chapterIndex + 1} 章"

    val (bg, fg) = when (settings.theme) {
        "sepia" -> ReaderSepia to ReaderOnSepia
        "green" -> ReaderGreen to ReaderOnGreen
        "night" -> ReaderBlack to ReaderOnBlack
        else -> ReaderPaper to ReaderOnPaper
    }
    val barSurface = if (settings.theme == "night") ReaderDarkGray else bg
    val textStyle = TextStyle(
        color = fg,
        fontSize = settings.fontSize.sp,
        lineHeight = (settings.fontSize * settings.lineHeight).sp,
        fontFamily = FontFamily.Serif,
    )

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(bg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
    ) {
        // roundToPx is a member extension on Dp (fun Dp.roundToPx()); it only
        // resolves inside a Density receiver scope, not as density.roundToPx(dp).
        val wPx = with(density) { (maxWidth - PAD_H.dp * 2).roundToPx() }
        val hPx = with(density) { (maxHeight - PAD_V.dp * 2).roundToPx() }

        var layoutChapter by remember { mutableStateOf(-1) }
        val layout by produceState<PageLayout?>(null, chapterIndex, wPx, hPx, settings.fontSize, settings.lineHeight) {
            value = null
            layoutChapter = -1
            val text = chapterText ?: return@produceState
            value = PageLayout.measure(textMeasurer, text, textStyle, hPx)
            layoutChapter = chapterIndex
        }
        val usableLayout = if (layoutChapter == chapterIndex) layout else null

        val pagerState = rememberPagerState(initialPage = 0) { usableLayout?.pageCount ?: 0 }

        // ---------------------------------------------------------- actions
        fun ttsCommand(action: String) {
            val intent = TtsCommands.serviceIntent(context, action)
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent)
            else context.startService(intent)
        }
        fun startTts() {
            val start = lastAbsOffset ?: chapterStart
            val intent = TtsCommands.startIntent(
                context, book.id, book.title, start,
                speed = ttsSettings.speed,
                pitch = ttsSettings.pitchBias,
                emotion = ttsSettings.emotionEnabled,
                narratorVoice = ttsSettings.narratorVoiceId,
                roleVoices = ttsSettings.roleVoiceIds,
            )
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent)
            else context.startService(intent)
        }
        fun ttsPlayPause() {
            val st = ttsStatus
            when {
                st == null || st.bookId != book.id -> {
                    if (st != null) ttsCommand(TtsCommands.ACTION_STOP)
                    startTts()
                }
                st.isPaused -> ttsCommand(TtsCommands.ACTION_RESUME)
                else -> ttsCommand(TtsCommands.ACTION_PAUSE)
            }
        }
        fun ttsCommandStop() = ttsCommand(TtsCommands.ACTION_STOP)

        fun prevChapter() {
            if (chapterIndex > 0) {
                chapterIndex--
                resumeWithin = Int.MAX_VALUE     // land on the chapter's last page
            }
        }
        fun nextChapter() {
            if (chapters.isNotEmpty() && chapterIndex < chapters.size - 1) {
                chapterIndex++
                resumeWithin = 0
            }
        }
        fun toggleBookmark() {
            val abs = lastAbsOffset ?: return
            val existing = bookmarks.firstOrNull { it.charOffset == abs }
            val l = usableLayout ?: return
            val excerpt = l.pageText(chapterText ?: "", pagerState.currentPage).trim()
                .take(24).ifBlank { chapterTitle }
            scope.launch {
                if (existing != null) viewModel.bookmarkStore.remove(existing.id)
                else viewModel.bookmarkStore.add(book.id, chapterIndex, abs, excerpt)
            }
        }
        fun jumpToBookmark(mark: Bookmark) {
            val pb = parsed ?: return
            val ci = pb.chapterAt(mark.charOffset)
            val ch = pb.chapters.getOrNull(ci)
            resumeWithin = if (ch != null) (mark.charOffset - ch.charOffset).toInt() else 0
            chapterIndex = ci
            showToc = false
        }

        // ---------------------------------------------------- jump / follow
        LaunchedEffect(chapterIndex, usableLayout) {
            val l = usableLayout ?: return@LaunchedEffect
            val within = resumeWithin ?: return@LaunchedEffect
            resumeWithin = null
            val page = l.pageForOffset(within).coerceIn(0, (l.pageCount - 1).coerceAtLeast(0))
            pagerState.scrollToPage(page)
        }

        LaunchedEffect(pagerState, usableLayout) {
            snapshotFlow { pagerState.settledPage }.collect { page ->
                val l = usableLayout ?: return@collect
                val ch = chapters.getOrNull(chapterIndex) ?: return@collect
                val abs = ch.charOffset + l.startOfPage(page)
                lastAbsOffset = abs
                viewModel.saveProgress(book.id, chapterIndex, abs)
            }
        }
        DisposableEffect(Unit) {
            onDispose {
                lastAbsOffset?.let { viewModel.saveProgress(book.id, chapterIndex, it) }
            }
        }

        LaunchedEffect(ttsStatus?.offset, ttsStatus?.isPlaying) {
            val st = ttsStatus ?: return@LaunchedEffect
            if (st.bookId != book.id || !autoFollow || !st.isPlaying) return@LaunchedEffect
            val pb = parsed ?: return@LaunchedEffect
            val ci = pb.chapterAt(st.offset)
            if (ci != chapterIndex) {
                val ch = pb.chapters.getOrNull(ci)
                resumeWithin = if (ch != null) (st.offset - ch.charOffset).toInt() else 0
                chapterIndex = ci
            }
        }
        LaunchedEffect(ttsStatus?.offset, usableLayout) {
            val st = ttsStatus ?: return@LaunchedEffect
            if (st.bookId != book.id || !autoFollow || !st.isPlaying) return@LaunchedEffect
            val pb = parsed ?: return@LaunchedEffect
            val ci = pb.chapterAt(st.offset)
            if (ci != chapterIndex) return@LaunchedEffect
            val ch = pb.chapters.getOrNull(ci) ?: return@LaunchedEffect
            val l = usableLayout ?: return@LaunchedEffect
            val page = l.pageForOffset((st.offset - ch.charOffset).toInt())
            if (page < l.pageCount && page != pagerState.currentPage) {
                pagerState.animateScrollToPage(page)
            }
        }

        // --------------------------------------------------------------- body
        if (parsed == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Text(
                        "正在解析…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = fg.copy(alpha = 0.7f),
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
            }
        } else {
            HorizontalPager(
                state = pagerState,
                beyondViewportPageCount = 1,
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures { tap ->
                            val w = size.width
                            when {
                                tap.x < w * 0.25f ->
                                    if (pagerState.currentPage > 0) {
                                        scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
                                    } else prevChapter()
                                tap.x > w * 0.75f ->
                                    if (pagerState.currentPage < pagerState.pageCount - 1) {
                                        scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                                    } else nextChapter()
                                else -> controlsVisible = !controlsVisible
                            }
                        }
                    },
            ) { page ->
                Text(
                    text = usableLayout?.pageText(chapterText ?: "", page) ?: "",
                    style = textStyle,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = PAD_H.dp, vertical = PAD_V.dp),
                )
            }
        }

        // ----------------------------------------------------------- top bar
        AnimatedVisibility(visible = controlsVisible, modifier = Modifier.align(Alignment.TopCenter)) {
            TopReaderBar(
                title = chapterTitle,
                bg = barSurface,
                hasBookmark = bookmarks.any { it.charOffset == lastAbsOffset },
                onBack = onBack,
                onBookmark = ::toggleBookmark,
                onToc = { showToc = true },
                onReaderSettings = { showReaderSettings = true },
                onTtsPanel = { showTtsPanel = true },
            )
        }

        // ------------------------------------------------- bottom controls
        Column(modifier = Modifier.align(Alignment.BottomCenter)) {
            AnimatedVisibility(visible = ttsActive) {
                TtsMiniBar(
                    status = ttsStatus ?: TtsStatus(bookId = book.id),
                    onPlayPause = ::ttsPlayPause,
                    onStop = ::ttsCommandStop,
                    onExpand = { showTtsPanel = true },
                    modifier = Modifier.background(barSurface),
                )
            }
            AnimatedVisibility(visible = controlsVisible) {
                BottomReaderBar(
                    currentPage = pagerState.currentPage,
                    pageCount = usableLayout?.pageCount ?: 0,
                    chapterTitle = chapterTitle,
                    onSeek = { page -> scope.launch { pagerState.scrollToPage(page) } },
                    onPrevChapter = ::prevChapter,
                    onNextChapter = ::nextChapter,
                    onOpenToc = { showToc = true },
                    bg = barSurface,
                )
            }
        }

        // -------------------------------------------------------------- sheets
        if (showToc) {
            TocSheet(
                chapters = chapters,
                currentIndex = chapterIndex,
                bookmarks = bookmarks,
                onPickChapter = { index ->
                    chapterIndex = index.coerceIn(0, chapters.lastIndex.coerceAtLeast(0))
                    resumeWithin = 0
                    showToc = false
                },
                onPickBookmark = ::jumpToBookmark,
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
        if (showTtsPanel) {
            TtsPanelSheet(
                settings = ttsSettings,
                status = ttsStatus ?: TtsStatus(bookId = book.id),
                voices = voices,
                autoFollow = autoFollow,
                onChange = { viewModel.updateTtsSettings(it) },
                onAutoFollow = { autoFollow = it },
                onPlayPause = ::ttsPlayPause,
                onStop = ::ttsCommandStop,
                onSkipBack = { ttsCommand(TtsCommands.ACTION_SKIP_BACK) },
                onSkipNext = { ttsCommand(TtsCommands.ACTION_SKIP_FORWARD) },
                onDismiss = { showTtsPanel = false },
            )
        }
    }
}

// ------------------------------------------------------------------- helpers

/** Absolute reading offset to resume at, tolerating both progress encodings. */
private fun resolveOffset(parsed: ParsedBook, progress: ReadingProgress?): Long {
    if (progress == null) return 0L
    val chapters = parsed.chapters
    if (chapters.isEmpty()) {
        return progress.charOffset.coerceIn(0L, maxOf(0L, parsed.text.length.toLong() - 1))
    }
    val ci = progress.chapterIndex.coerceIn(0, chapters.size - 1)
    val ch = chapters[ci]
    val start = ch.charOffset
    val end = ch.charOffset + ch.charLength
    val p = progress.charOffset
    return if (p in start..end) p else start
}

@Composable
private fun TopReaderBar(
    title: String,
    bg: Color,
    hasBookmark: Boolean,
    onBack: () -> Unit,
    onBookmark: () -> Unit,
    onToc: () -> Unit,
    onReaderSettings: () -> Unit,
    onTtsPanel: () -> Unit,
) {
    Surface(color = bg, shadowElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onBookmark) {
                Icon(
                    if (hasBookmark) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                    contentDescription = "书签",
                )
            }
            IconButton(onClick = onToc) {
                Icon(Icons.AutoMirrored.Filled.List, contentDescription = "目录")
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
) {
    Surface(color = bg, shadowElevation = 6.dp, modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            val lastIndex = (pageCount - 1).coerceAtLeast(0)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(text = "${currentPage + 1}", style = MaterialTheme.typography.labelMedium)
                Slider(
                    value = currentPage.coerceIn(0, lastIndex).toFloat(),
                    onValueChange = { onSeek(it.toInt()) },
                    valueRange = 0f..lastIndex.toFloat().coerceAtLeast(1f),
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
                Text(text = "/ $pageCount", style = MaterialTheme.typography.labelMedium)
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
