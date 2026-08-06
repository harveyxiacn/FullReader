package com.fullreader.app.ui.reader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fullreader.app.data.books.BookChapter
import com.fullreader.app.data.books.Bookmark

/** Table of contents + bookmarks for the open book. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TocSheet(
    chapters: List<BookChapter>,
    currentIndex: Int,
    bookmarks: List<Bookmark>,
    onPickChapter: (Int) -> Unit,
    onPickBookmark: (Bookmark) -> Unit,
    onRemoveBookmark: (Bookmark) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        LazyColumn(
            modifier = Modifier.fillMaxHeight(0.82f),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            item {
                Text(
                    text = "目录",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                )
            }
            if (chapters.isEmpty()) {
                item {
                    Text(
                        text = "未检测到章节，以整本连续排版。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    )
                }
            } else {
                itemsIndexed(chapters) { index, ch ->
                    val selected = index == currentIndex
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPickChapter(index) }
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = ch.title.ifBlank { "第 ${index + 1} 章" },
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (selected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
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
            if (bookmarks.isNotEmpty()) {
                item {
                    Text(
                        text = "书签",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                    )
                }
                itemsIndexed(bookmarks) { _, mark ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPickBookmark(mark) }
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Filled.Bookmark,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = mark.excerpt.ifBlank { "书签" },
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 12.dp),
                        )
                        Text(
                            text = "删除",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.clickable { onRemoveBookmark(mark) },
                        )
                    }
                }
            }
        }
    }
}

/** Single-column reader settings: font size, line height, color theme. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderSettingsSheet(
    settings: com.fullreader.app.ui.settings.SettingsStore.ReaderSettings,
    onChange: (com.fullreader.app.ui.settings.SettingsStore.ReaderSettings) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = "阅读设置",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "字号",
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f),
                )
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
            Text("行距", style = MaterialTheme.typography.bodyLarge)
            Slider(
                value = settings.lineHeight,
                onValueChange = { onChange(settings.copy(lineHeight = it)) },
                valueRange = 1.2f..2.2f,
            )
            Text("主题", style = MaterialTheme.typography.bodyLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ThemeChip("米黄", "paper", settings.theme) { onChange(settings.copy(theme = it)) }
                ThemeChip("羊皮纸", "sepia", settings.theme) { onChange(settings.copy(theme = it)) }
                ThemeChip("护眼绿", "green", settings.theme) { onChange(settings.copy(theme = it)) }
                ThemeChip("夜间", "night", settings.theme) { onChange(settings.copy(theme = it)) }
            }
        }
    }
}

@Composable
private fun ThemeChip(label: String, value: String, current: String, onPick: (String) -> Unit) {
    androidx.compose.material3.FilterChip(
        selected = current == value,
        onClick = { onPick(value) },
        label = { Text(label) },
    )
}
