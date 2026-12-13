package com.fullreader.app.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fullreader.app.data.books.BookChapter
import com.fullreader.app.data.books.Bookmark
import com.fullreader.app.ui.settings.SettingsStore
import com.fullreader.app.ui.theme.ReaderPalette
import com.fullreader.app.ui.theme.ReaderThemes
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Table of contents + bookmarks for the open book, split into two tabs so a
 * long web-novel's chapter list and its bookmarks don't fight for space.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TocSheet(
    chapters: List<BookChapter>,
    recorded: Set<Int>,
    currentIndex: Int,
    bookmarks: List<Bookmark>,
    onPickChapter: (Int) -> Unit,
    onPickBookmark: (Bookmark) -> Unit,
    onRemoveBookmark: (Bookmark) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var tabIndex by remember { mutableIntStateOf(0) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.86f),
        ) {
            Text(
                text = "书籍导航",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
            )
            TabRow(selectedTabIndex = tabIndex) {
                Tab(selected = tabIndex == 0, onClick = { tabIndex = 0 }, text = { Text("目录") })
                Tab(selected = tabIndex == 1, onClick = { tabIndex = 1 }, text = { Text("书签") })
            }
            Box(modifier = Modifier.weight(1f)) {
                when (tabIndex) {
                    0 -> ChapterListTab(
                        chapters = chapters,
                        recorded = recorded,
                        currentIndex = currentIndex,
                        onPickChapter = onPickChapter,
                    )
                    else -> BookmarkListTab(
                        bookmarks = bookmarks,
                        chapters = chapters,
                        onPickBookmark = onPickBookmark,
                        onRemoveBookmark = onRemoveBookmark,
                    )
                }
            }
        }
    }
}

/** Chapter list with a filter field, 正序/倒序 toggle, and auto-scroll-to-current. */
@Composable
private fun ChapterListTab(
    chapters: List<BookChapter>,
    recorded: Set<Int>,
    currentIndex: Int,
    onPickChapter: (Int) -> Unit,
) {
    var filter by remember { mutableStateOf("") }
    var ascending by remember { mutableStateOf(true) }
    var voicedOnly by remember { mutableStateOf(false) }
    val displayed = remember(chapters, filter, ascending, recorded, voicedOnly) {
        val indexed = chapters.withIndex().filter { !voicedOnly || it.index in recorded }
        val filtered = if (filter.isBlank()) {
            indexed
        } else {
            indexed.filter { (_, ch) -> ch.title.contains(filter, ignoreCase = true) }
        }
        if (ascending) filtered else filtered.reversed()
    }
    val listState = rememberLazyListState()
    // A 2000-chapter web novel is unusable if opening the sheet doesn't land
    // you on the chapter you are reading, so scroll there once on open.
    LaunchedEffect(voicedOnly, ascending, filter) {
        val pos = displayed.indexOfFirst { it.index == currentIndex }
        if (displayed.isNotEmpty()) listState.scrollToItem(pos.coerceAtLeast(0))
    }
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = filter,
                onValueChange = { filter = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                placeholder = { Text("搜索章节标题") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (filter.isNotEmpty()) {
                        IconButton(onClick = { filter = "" }) {
                            Icon(Icons.Filled.Clear, contentDescription = "清除搜索")
                        }
                    }
                },
            )
            AssistChip(
                onClick = { ascending = !ascending },
                label = { Text(if (ascending) "正序" else "倒序") },
            )
        }
        if (recorded.isNotEmpty() && chapters.size > 1) {
            FilterChip(
                selected = voicedOnly,
                onClick = { voicedOnly = !voicedOnly },
                label = { Text("只看已配音 · ${recorded.size} 章") },
                leadingIcon = { Icon(Icons.Filled.GraphicEq, null, modifier = Modifier.size(18.dp)) },
                modifier = Modifier.padding(horizontal = 20.dp),
            )
        }
        when {
            chapters.isEmpty() -> EmptyHint("未检测到章节，以整本连续排版。")
            displayed.isEmpty() -> EmptyHint("未找到匹配的章节。")
            else -> LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                items(displayed, key = { it.index }) { (index, ch) ->
                    val selected = index == currentIndex
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { onPickChapter(index) }
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = ch.title.ifBlank { "第 ${index + 1} 章" },
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = formatChapterLength(ch.charLength),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (index in recorded) {
                            Icon(Icons.Filled.GraphicEq, "已配音", tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp))
                        }
                        if (selected) {
                            Text(
                                text = "阅读中",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Bookmarks tab: excerpt, owning chapter, creation time, and a delete action. */
@Composable
private fun BookmarkListTab(
    bookmarks: List<Bookmark>,
    chapters: List<BookChapter>,
    onPickBookmark: (Bookmark) -> Unit,
    onRemoveBookmark: (Bookmark) -> Unit,
) {
    if (bookmarks.isEmpty()) {
        EmptyHint("暂无书签，阅读时点击书签图标即可添加。")
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        items(bookmarks, key = { it.id }) { mark ->
            val chapterTitle = chapters.getOrNull(mark.chapterIndex)?.title
                ?.ifBlank { "第 ${mark.chapterIndex + 1} 章" }
                ?: "第 ${mark.chapterIndex + 1} 章"
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable { onPickBookmark(mark) }
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Filled.Bookmark,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 12.dp),
                ) {
                    Text(
                        text = mark.excerpt.ifBlank { "书签" },
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "$chapterTitle · ${formatBookmarkTime(mark.createdAt)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = { onRemoveBookmark(mark) }) {
                    Icon(
                        Icons.Filled.Delete,
                        contentDescription = "删除书签",
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyHint(text: String) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 32.dp),
        )
    }
}

private fun formatChapterLength(charLength: Int): String {
    if (charLength < 1000) return "约 ${charLength.coerceAtLeast(0)} 字"
    val qianzi = charLength / 1000.0
    return "约 ${"%.1f".format(qianzi)} 千字"
}

private fun formatBookmarkTime(millis: Long): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(millis))

/**
 * In-reader quick-settings sheet: fast to use, not exhaustive. Rarely-changed
 * items live behind a 更多设置 expander so the common controls stay on one
 * screen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderSettingsSheet(
    settings: SettingsStore.ReaderSettings,
    onChange: (SettingsStore.ReaderSettings) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("阅读设置", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("字号", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                OutlinedButton(
                    onClick = { onChange(settings.copy(fontSize = (settings.fontSize - 2).coerceAtLeast(12))) },
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                ) { Text("A−") }
                Text(
                    text = "${settings.fontSize}",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier
                        .padding(horizontal = 14.dp)
                        .weight(0.6f),
                    textAlign = TextAlign.Center,
                )
                OutlinedButton(
                    onClick = { onChange(settings.copy(fontSize = (settings.fontSize + 2).coerceAtMost(30))) },
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                ) { Text("A＋") }
            }

            LabeledSlider("行距", settings.lineHeight, 1.2f..2.2f) { onChange(settings.copy(lineHeight = it)) }
            LabeledSlider("段间距", settings.paragraphSpacing, 0f..1.2f) { onChange(settings.copy(paragraphSpacing = it)) }

            Text("主题", style = MaterialTheme.typography.bodyLarge)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                ReaderThemes.All.forEach { palette ->
                    ThemeSwatch(
                        palette = palette,
                        selected = settings.theme == palette.key,
                        onClick = { onChange(settings.copy(theme = palette.key)) },
                    )
                }
            }

            Text("翻页方式", style = MaterialTheme.typography.bodyLarge)
            SegmentedPicker(
                options = listOf(
                    "仿真" to "curl",
                    "覆盖" to "cover",
                    "平移" to "slide",
                    "无动画" to "none",
                    "上下滚动" to "scroll",
                ),
                selected = settings.pageMode,
                onSelect = { onChange(settings.copy(pageMode = it)) },
            )

            Text("字体", style = MaterialTheme.typography.bodyLarge)
            SegmentedPicker(
                options = listOf("衬线" to "serif", "黑体" to "sans", "系统" to "system"),
                selected = settings.fontFamily,
                onSelect = { onChange(settings.copy(fontFamily = it)) },
            )

            Text("页边距  ${settings.marginH}dp", style = MaterialTheme.typography.bodyLarge)
            Slider(
                value = settings.marginH.toFloat(),
                onValueChange = { h ->
                    val hi = h.toInt()
                    onChange(settings.copy(marginH = hi, marginV = (hi * 1.2f).toInt()))
                },
                valueRange = 8f..48f,
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("首行缩进", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Switch(
                    checked = settings.firstLineIndent,
                    onCheckedChange = { onChange(settings.copy(firstLineIndent = it)) },
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("加粗", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Switch(checked = settings.bold, onCheckedChange = { onChange(settings.copy(bold = it)) })
            }

            Text("亮度", style = MaterialTheme.typography.bodyLarge)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("跟随系统", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Switch(
                    checked = settings.brightness < 0f,
                    onCheckedChange = { follow -> onChange(settings.copy(brightness = if (follow) -1f else 0.5f)) },
                )
            }
            Slider(
                value = if (settings.brightness < 0f) 0.5f else settings.brightness,
                onValueChange = { onChange(settings.copy(brightness = it)) },
                valueRange = 0f..1f,
                enabled = settings.brightness >= 0f,
            )

            ExpandableSettingsSection(title = "更多设置") {
                SwitchSettingRow(
                    title = "保持屏幕常亮",
                    subtitle = "阅读时不自动熄屏",
                    checked = settings.keepScreenOn,
                    onCheckedChange = { onChange(settings.copy(keepScreenOn = it)) },
                )
                SwitchSettingRow(
                    title = "全屏阅读",
                    subtitle = "隐藏状态栏与导航栏，获得更大阅读区域",
                    checked = settings.fullscreen,
                    onCheckedChange = { onChange(settings.copy(fullscreen = it)) },
                )
                SwitchSettingRow(
                    title = "显示页脚",
                    subtitle = "显示页码与阅读进度",
                    checked = settings.showFooter,
                    onCheckedChange = { onChange(settings.copy(showFooter = it)) },
                )
                SwitchSettingRow(
                    title = "音量键翻页",
                    subtitle = "使用音量键切换上一页/下一页",
                    checked = settings.volumeKeyTurn,
                    onCheckedChange = { onChange(settings.copy(volumeKeyTurn = it)) },
                )
            }
        }
    }
}

@Composable
private fun LabeledSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    Column {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        Slider(value = value, onValueChange = onValueChange, valueRange = range)
    }
}

/** A circular colour swatch built from a [ReaderPalette], ringed and checked when selected. */
@Composable
private fun ThemeSwatch(
    palette: ReaderPalette,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(palette.background)
            .border(2.dp, palette.onBackground, CircleShape)
            .clickable(onClickLabel = "${palette.label}主题", onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Icon(
                Icons.Filled.Check,
                contentDescription = "${palette.label}（当前）",
                tint = palette.onBackground,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/** Single-choice segmented control, e.g. 翻页方式 / 字体. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SegmentedPicker(
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
) {
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        options.forEachIndexed { index, (label, value) ->
            SegmentedButton(
                selected = value == selected,
                onClick = { onSelect(value) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                label = { Text(label) },
            )
        }
    }
}

/** Collapsible block for the rarely-changed reader settings. */
@Composable
private fun ExpandableSettingsSection(
    title: String,
    content: @Composable () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text(
                text = if (expanded) "收起" else "展开",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        if (expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 4.dp)) {
                content()
            }
        }
    }
}

@Composable
private fun SwitchSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
