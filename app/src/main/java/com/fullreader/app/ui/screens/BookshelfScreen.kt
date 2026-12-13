package com.fullreader.app.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.fullreader.app.tts.TtsCommands
import com.fullreader.app.tts.TtsStatusHolder
import com.fullreader.app.tts.studio.StudioStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import coil.compose.AsyncImage
import com.fullreader.app.R
import com.fullreader.app.data.books.Book
import com.fullreader.app.data.books.BookFormat
import com.fullreader.app.ui.MainViewModel
import com.fullreader.app.ui.components.BookCover
import com.fullreader.app.ui.components.FormatBadge
import com.fullreader.app.ui.components.ReadingProgressBar
import com.fullreader.app.ui.settings.SettingsStore
import java.io.File
import java.text.SimpleDateFormat
import java.text.Collator
import java.util.Date
import java.util.Locale

/**
 * The bookshelf: a "continue reading" hero for the last book touched, then the
 * full library as a searchable, sortable grid or list. Progress is read from
 * [MainViewModel.progress] via [collectAsStateWithLifecycle] so the UI actually
 * recomposes as reading advances — the previous implementation read a
 * [kotlinx.coroutines.flow.MutableStateFlow]'s `.value` directly inside
 * composition, which never triggered recomposition, and divided by
 * `book.chapterCount`, which nothing ever wrote.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookshelfScreen(
    viewModel: MainViewModel,
    onOpenBook: (Book) -> Unit,
    onListenBook: (Book) -> Unit,
    onImport: () -> Unit,
) {
    val books by viewModel.books.collectAsStateWithLifecycle()
    val importProgress by viewModel.importProgress.collectAsStateWithLifecycle()
    val progress by viewModel.progress.collectAsStateWithLifecycle()
    val covers by viewModel.covers.collectAsStateWithLifecycle()
    val shelfSettings by viewModel.shelfSettings.collectAsStateWithLifecycle(
        initialValue = SettingsStore.ShelfSettings(),
    )

    var searchActive by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var formatFilter by rememberSaveable { mutableStateOf<BookFormat?>(null) }
    var audioOnly by rememberSaveable { mutableStateOf(false) }
    val receipt by viewModel.voiceReceipt.collectAsStateWithLifecycle()
    val app = LocalContext.current.applicationContext
    var voiced by remember { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(books, receipt) {
        voiced = withContext(Dispatchers.IO) { StudioStore(app).recordedBookIds(books) }
    }
    var actionBook by remember { mutableStateOf<Book?>(null) }
    var detailsBook by remember { mutableStateOf<Book?>(null) }
    var removeCandidate by remember { mutableStateOf<Book?>(null) }

    val listeningId by remember {
        TtsStatusHolder.state.map { s -> s?.takeIf { it.isPlaying || it.isPaused }?.bookId }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null)
    val heroBook = remember(books, progress, listeningId) {
        books.firstOrNull { it.id == listeningId }
            ?: books.filter { it.id in progress }.maxByOrNull { progress.getValue(it.id).updatedAt }
    }

    val formats = remember(books) { books.map { it.format }.distinct().sortedBy { it.name } }
    val visibleBooks = remember(books, searchQuery, formatFilter, shelfSettings.sort, progress, voiced, audioOnly) {
        val query = searchQuery.trim()
        val filtered = books.filter {
            (!audioOnly || it.id in voiced) && (formatFilter == null || it.format == formatFilter) &&
                (it.title.contains(query, ignoreCase = true) || it.author.contains(query, ignoreCase = true) ||
                    it.fileName.contains(query, ignoreCase = true))
        }
        when (shelfSettings.sort) {
            "added" -> filtered.sortedByDescending { it.addedAt }
            "title" -> filtered.sortedWith(compareBy(Collator.getInstance(Locale.CHINA)) { it.title })
            else -> filtered.sortedByDescending { progress[it.id]?.updatedAt ?: 0L }
        }
    }

    Scaffold(
        topBar = {
            BookshelfTopBar(
                hasBooks = books.isNotEmpty(),
                onDemo = { viewModel.openDramaSample(onListenBook) },
                searchActive = searchActive,
                onToggleSearch = {
                    searchActive = !searchActive
                    if (!searchActive) {
                        searchQuery = ""
                        formatFilter = null
                        audioOnly = false
                    }
                },
                shelfSettings = shelfSettings,
                onShelfSettingsChange = { viewModel.updateShelfSettings(it) },
            )
        },
        floatingActionButton = {
            if (books.isNotEmpty() && !searchActive && importProgress == null) FloatingActionButton(onClick = onImport) {
                Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.import_books))
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
        ) {
            if (searchActive) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("搜索书名或作者") },
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Filled.Close, contentDescription = "清空搜索")
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                )
                if (voiced.isNotEmpty() || audioOnly || formats.size > 1 || formatFilter != null) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(selected = formatFilter == null && !audioOnly,
                            onClick = { formatFilter = null; audioOnly = false }, label = { Text("全部") })
                        if (voiced.isNotEmpty() || audioOnly) {
                            FilterChip(
                                selected = audioOnly,
                                onClick = { audioOnly = !audioOnly },
                                leadingIcon = { Icon(Icons.Filled.Headphones, null, Modifier.size(18.dp)) },
                                label = { Text("已配音") },
                            )
                        }
                        if (formats.size > 1 || formatFilter != null) formats.forEach { format ->
                            FilterChip(
                                selected = formatFilter == format,
                                onClick = { formatFilter = format.takeUnless { it == formatFilter } },
                                label = { Text(if (format == BookFormat.UNKNOWN) "其他" else format.name) },
                            )
                        }
                    }
                }
            }

            importProgress?.let { batch ->
                Text("正在导入 ${batch.processed + 1} / ${batch.total}", modifier = Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.labelMedium)
                LinearProgressIndicator(progress = { batch.processed.toFloat() / batch.total }, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp))
            }
            if (heroBook != null && !searchActive) {
                ContinueReadingCard(
                    book = heroBook,
                    hasAudio = heroBook.id in voiced,
                    coverFile = covers[heroBook.id],
                    progress = viewModel.progressFraction(heroBook.id),
                    onClick = { onOpenBook(heroBook) },
                    onListen = { onListenBook(heroBook) },
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                when {
                    books.isEmpty() && importProgress == null ->
                        EmptyShelf(onImport, onDemo = { viewModel.openDramaSample(onListenBook) })
                    books.isEmpty() -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                    visibleBooks.isEmpty() -> EmptySearchResult {
                        searchQuery = ""
                        formatFilter = null
                        audioOnly = false
                    }
                    shelfSettings.layout == "list" -> BookList(
                        books = visibleBooks,
                        coverFileOf = { covers[it.id] },
                        progressOf = { viewModel.progressFraction(it.id) },
                        lastReadOf = { progress[it.id]?.updatedAt },
                        voiced = voiced,
                        onListen = onListenBook,
                        onOpen = onOpenBook,
                        onLongPress = { actionBook = it },
                        modifier = Modifier.fillMaxSize(),
                    )
                    else -> BookGrid(
                        books = visibleBooks,
                        voiced = voiced,
                        onListen = onListenBook,
                        coverFileOf = { covers[it.id] },
                        progressOf = { viewModel.progressFraction(it.id) },
                        onOpen = onOpenBook,
                        onLongPress = { actionBook = it },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }

    actionBook?.let { book ->
        BookActionSheet(
            book = book,
            onDismiss = { actionBook = null },
            onContinueReading = { onOpenBook(book) },
            onShowDetails = { detailsBook = book },
            onRemove = { removeCandidate = book },
        )
    }

    detailsBook?.let { book ->
        BookDetailsDialog(
            book = book,
            progress = viewModel.progressFraction(book.id),
            onDismiss = { detailsBook = null },
        )
    }

    removeCandidate?.let { book ->
        AlertDialog(
            onDismissRequest = { removeCandidate = null },
            title = { Text("移出书架") },
            text = { Text("要删除「${book.title}」吗？这不会删除原文件。") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.removeBook(book)
                    removeCandidate = null
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { removeCandidate = null }) { Text("取消") }
            },
        )
    }
}

/** Top bar: app name, search toggle, and an overflow menu for sort + layout. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BookshelfTopBar(
    hasBooks: Boolean,
    onDemo: () -> Unit,
    searchActive: Boolean,
    onToggleSearch: () -> Unit,
    shelfSettings: SettingsStore.ShelfSettings,
    onShelfSettingsChange: (SettingsStore.ShelfSettings) -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    TopAppBar(
        title = { Text("FullReader 书架") },
        actions = {
            if (hasBooks || searchActive) IconButton(onClick = onToggleSearch) {
                Icon(
                    imageVector = if (searchActive) Icons.Filled.Close else Icons.Filled.Search,
                    contentDescription = if (searchActive) "关闭搜索" else "搜索书籍",
                )
            }
            IconButton(onClick = { menuExpanded = true }) {
                Icon(Icons.Filled.MoreVert, contentDescription = "排序与显示方式")
            }
            DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                Text(
                    text = "排序方式",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )
                SortMenuEntry("最近阅读", "recent", shelfSettings.sort) {
                    onShelfSettingsChange(shelfSettings.copy(sort = it))
                    menuExpanded = false
                }
                SortMenuEntry("最近添加", "added", shelfSettings.sort) {
                    onShelfSettingsChange(shelfSettings.copy(sort = it))
                    menuExpanded = false
                }
                SortMenuEntry("书名", "title", shelfSettings.sort) {
                    onShelfSettingsChange(shelfSettings.copy(sort = it))
                    menuExpanded = false
                }
                HorizontalDivider()
                Text(
                    text = "显示方式",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )
                LayoutMenuEntry("网格", "grid", Icons.Filled.GridView, shelfSettings.layout) {
                    onShelfSettingsChange(shelfSettings.copy(layout = it))
                    menuExpanded = false
                }
                LayoutMenuEntry("列表", "list", Icons.AutoMirrored.Filled.List, shelfSettings.layout) {
                    onShelfSettingsChange(shelfSettings.copy(layout = it))
                    menuExpanded = false
                }
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text("打开广播剧示例") },
                    onClick = { menuExpanded = false; onDemo() },
                )
            }
        },
    )
}

@Composable
private fun SortMenuEntry(label: String, value: String, current: String, onPick: (String) -> Unit) {
    DropdownMenuItem(
        text = { Text(label) },
        leadingIcon = {
            if (current == value) {
                Icon(Icons.Filled.Check, contentDescription = null)
            } else {
                Spacer(Modifier.size(24.dp))
            }
        },
        onClick = { onPick(value) },
    )
}

@Composable
private fun LayoutMenuEntry(
    label: String,
    value: String,
    icon: ImageVector,
    current: String,
    onPick: (String) -> Unit,
) {
    DropdownMenuItem(
        text = { Text(label) },
        leadingIcon = { Icon(icon, contentDescription = null) },
        trailingIcon = {
            if (current == value) Icon(Icons.Filled.Check, contentDescription = "当前选中")
        },
        onClick = { onPick(value) },
    )
}

/** Hero card for the most recently read book; hidden entirely when nothing has been read yet. */
@Composable
private fun ContinueReadingCard(
    book: Book,
    hasAudio: Boolean,
    coverFile: File?,
    progress: Float,
    onClick: () -> Unit,
    onListen: () -> Unit,
) {
    val context = LocalContext.current
    val status by TtsStatusHolder.state.collectAsStateWithLifecycle()
    val active = status?.takeIf { it.bookId == book.id && (it.isPlaying || it.isPaused) }
    val playing = active?.isPlaying == true
    val recording = active?.track
    val fraction = active?.positionInBook?.coerceIn(0f, 1f) ?: progress
    Card(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BookCover(book = book, coverFile = coverFile, modifier = Modifier.width(64.dp), compact = true)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 16.dp),
            ) {
                Text(
                    text = when {
                        playing -> "正在收听"
                        active != null -> "收听已暂停"
                        fraction >= 1f -> "已读完"
                        hasAudio -> "继续收听"
                        else -> stringResource(R.string.continue_reading)
                    },
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = book.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = active?.currentText?.takeIf { it.isNotBlank() }
                        ?: if (book.isSample) "原创短篇 · 旁白与两位角色" else book.author.ifBlank { "佚名" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth(), drawStopIndicator = {})
                Text(
                    text = if (recording != null) {
                        val who = active.speaker.ifBlank { "旁白" }
                        val seconds = recording.elapsedMs / 1000
                        "$who · ${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
                    } else "已读 ${(fraction * 100).toInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            FilledIconButton(onClick = {
                if (active != null) {
                    val action = if (playing) TtsCommands.ACTION_PAUSE else TtsCommands.ACTION_RESUME
                    context.startService(TtsCommands.serviceIntent(context, action))
                } else onListen()
            }, enabled = active?.preparing != true, modifier = Modifier.size(48.dp)) {
                Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = when {
                        playing -> "暂停朗读"
                        fraction >= 1f -> "从头收听${book.title}"
                        else -> "继续收听${book.title}"
                    })
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookGrid(
    books: List<Book>,
    voiced: Set<String>,
    onListen: (Book) -> Unit,
    coverFileOf: (Book) -> File?,
    progressOf: (Book) -> Float,
    onOpen: (Book) -> Unit,
    onLongPress: (Book) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 104.dp),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 88.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        modifier = modifier,
    ) {
        items(books, key = { it.id }) { book ->
            BookGridItem(
                book = book,
                onListen = if (book.id in voiced) ({ onListen(book) }) else null,
                coverFile = coverFileOf(book),
                progress = progressOf(book),
                onClick = { onOpen(book) },
                onLongPress = { onLongPress(book) },
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookGridItem(
    book: Book,
    onListen: (() -> Unit)?,
    coverFile: File?,
    progress: Float,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
) {
    Column(
        modifier = Modifier.combinedClickable(onClick = onClick, onLongClick = onLongPress),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box {
            BookCover(book = book, coverFile = coverFile, modifier = Modifier.fillMaxWidth())
            if (onListen != null) {
                IconButton(onClick = onListen, modifier = Modifier.align(Alignment.BottomEnd)) {
                    Icon(
                        Icons.Filled.Headphones, contentDescription = "收听${book.title}",
                        tint = Color.White,
                        modifier = Modifier.size(31.dp).background(Color(0xCC172626), CircleShape).padding(6.dp),
                    )
                }
            }
        }
        Text(
            text = book.title,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        ReadingProgressBar(progress = progress)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookList(
    books: List<Book>,
    voiced: Set<String>,
    onListen: (Book) -> Unit,
    coverFileOf: (Book) -> File?,
    progressOf: (Book) -> Float,
    lastReadOf: (Book) -> Long?,
    onOpen: (Book) -> Unit,
    onLongPress: (Book) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        contentPadding = PaddingValues(top = 4.dp, bottom = 88.dp),
        modifier = modifier,
    ) {
        items(books, key = { it.id }) { book ->
            BookListItem(
                book = book,
                onListen = if (book.id in voiced) ({ onListen(book) }) else null,
                coverFile = coverFileOf(book),
                progress = progressOf(book),
                lastReadAt = lastReadOf(book),
                onClick = { onOpen(book) },
                onLongPress = { onLongPress(book) },
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookListItem(
    book: Book,
    onListen: (() -> Unit)?,
    coverFile: File?,
    progress: Float,
    lastReadAt: Long?,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongPress)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BookCover(book = book, coverFile = coverFile, modifier = Modifier.width(44.dp), compact = true)
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = book.title,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(6.dp))
                FormatBadge(format = book.format)
            }
            Text(
                text = book.author.ifBlank { "佚名" },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            ReadingProgressBar(progress = progress, modifier = Modifier.fillMaxWidth())
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(text = "${(progress * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
            lastReadAt?.let {
                Text(
                    text = formatRelativeTime(it),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (onListen != null) {
            IconButton(onClick = onListen) {
                Icon(Icons.Filled.Headphones, contentDescription = "收听${book.title}",
                    tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

/** Long-press action sheet: continue reading / details / remove from shelf. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BookActionSheet(
    book: Book,
    onDismiss: () -> Unit,
    onContinueReading: () -> Unit,
    onShowDetails: () -> Unit,
    onRemove: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 8.dp),
        ) {
            Text(
                text = book.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
            )
            ActionSheetRow(icon = Icons.Filled.PlayArrow, label = stringResource(R.string.continue_reading)) {
                onContinueReading()
                onDismiss()
            }
            ActionSheetRow(icon = Icons.Filled.Info, label = "书籍详情") {
                onShowDetails()
                onDismiss()
            }
            ActionSheetRow(
                icon = Icons.Filled.Delete,
                label = "移出书架",
                tint = MaterialTheme.colorScheme.error,
            ) {
                onRemove()
                onDismiss()
            }
        }
    }
}

@Composable
private fun ActionSheetRow(
    icon: ImageVector,
    label: String,
    tint: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Icon(icon, contentDescription = null, tint = tint)
        Text(label, style = MaterialTheme.typography.bodyLarge, color = tint)
    }
}

/** Book detail dialog: everything long-press → 书籍详情 promises. */
@Composable
private fun BookDetailsDialog(book: Book, progress: Float, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("书籍详情") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DetailRow("书名", book.title)
                DetailRow("作者", book.author.ifBlank { "佚名" })
                DetailRow("格式", book.format.name)
                DetailRow("大小", formatFileSize(book.sizeBytes))
                DetailRow("章节数", if (book.chapterCount > 0) "${book.chapterCount}" else "未知")
                DetailRow("进度", "${(progress * 100).toInt()}%")
                DetailRow("源文件", book.fileName)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        },
    )
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(72.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun EmptyShelf(onImport: () -> Unit, onDemo: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            Icons.AutoMirrored.Filled.LibraryBooks,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(56.dp),
        )
        Text(
            text = "导入你的第一本书",
            style = MaterialTheme.typography.titleLarge,
            fontFamily = FontFamily.Serif,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 16.dp),
        )
        Text(
            text = "EPUB · MOBI · AZW3 · PDF · TXT\n可多选书籍，或同时选择一本书和它的配音包",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 320.dp).padding(top = 8.dp, bottom = 20.dp),
        )
        Button(onClick = onImport, modifier = Modifier.heightIn(min = 48.dp).widthIn(min = 148.dp)) {
            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Text("选择书籍")
        }
        Spacer(Modifier.height(36.dp))
        Card(
            onClick = onDemo,
            modifier = Modifier.widthIn(max = 344.dp).fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            shape = MaterialTheme.shapes.large,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AsyncImage(
                    model = R.drawable.rain_cover,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(58.dp, 80.dp).clip(MaterialTheme.shapes.small),
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("试听广播剧", style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary)
                    Text("雨停之前", style = MaterialTheme.typography.titleMedium,
                        fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold)
                    Text("旁白与两位角色 · 离线播放", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(Icons.Filled.PlayArrow, contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
            }
        }
    }
}

@Composable
private fun EmptySearchResult(onClear: () -> Unit) {
    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = "未找到匹配的书籍",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = onClear) { Text("清除筛选") }
    }
}

private fun formatFileSize(bytes: Long): String = when {
    bytes >= 1024 * 1024 -> "%.1f MB".format(bytes / (1024f * 1024f))
    bytes >= 1024 -> "%.1f KB".format(bytes / 1024f)
    else -> "$bytes B"
}

private fun formatRelativeTime(millis: Long): String {
    val diff = (System.currentTimeMillis() - millis).coerceAtLeast(0)
    val minute = 60_000L
    val hour = 60 * minute
    val day = 24 * hour
    return when {
        diff < minute -> "刚刚"
        diff < hour -> "${diff / minute} 分钟前"
        diff < day -> "${diff / hour} 小时前"
        diff < 7 * day -> "${diff / day} 天前"
        else -> SimpleDateFormat("MM-dd", Locale.CHINA).format(Date(millis))
    }
}
