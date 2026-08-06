package com.fullreader.app.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fullreader.app.data.books.Book
import com.fullreader.app.ui.MainViewModel
import com.fullreader.app.ui.components.BookCover
import com.fullreader.app.ui.components.ReadingProgressBar

@Composable
fun BookshelfScreen(
    viewModel: MainViewModel,
    onOpenBook: (Book) -> Unit,
    onImport: () -> Unit,
) {
    val books by viewModel.books.collectAsStateWithLifecycle()
    val importing by viewModel.importing.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {},
        floatingActionButton = {
            FloatingActionButton(onClick = onImport) {
                Icon(Icons.Filled.Add, contentDescription = "导入书籍")
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when {
                books.isEmpty() && !importing -> EmptyShelf(onImport)
                books.isEmpty() -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                else -> BookGrid(
                    books = books,
                    progressOf = { b ->
                        val p = viewModel.progressStore.progressOf(b.id) ?: return@BookGrid 0f
                        if (b.chapterCount > 0) {
                            (p.chapterIndex.toFloat() / b.chapterCount).coerceIn(0f, 1f)
                        } else 0f
                    },
                    onOpen = onOpenBook,
                    onRemove = { viewModel.removeBook(it) },
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookGrid(
    books: List<Book>,
    progressOf: (Book) -> Float,
    onOpen: (Book) -> Unit,
    onRemove: (Book) -> Unit,
) {
    var pendingRemove by remember { mutableStateOf<Book?>(null) }

    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(books, key = { it.id }) { book ->
            BookGridItem(
                book = book,
                progress = progressOf(book),
                onClick = { onOpen(book) },
                onLongPress = { pendingRemove = book },
            )
        }
    }

    pendingRemove?.let { book ->
        AlertDialog(
            onDismissRequest = { pendingRemove = null },
            title = { Text("移出书架") },
            text = { Text("要删除「${book.title}」吗？这不会删除原文件。") },
            confirmButton = {
                TextButton(onClick = {
                    onRemove(book)
                    pendingRemove = null
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { pendingRemove = null }) { Text("取消") }
            },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookGridItem(
    book: Book,
    progress: Float,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
) {
    Column(
        modifier = Modifier
            .combinedClickable(onClick = onClick, onLongClick = onLongPress),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box {
            BookCover(
                book = book,
                coverFile = null,
                modifier = Modifier.fillMaxWidth(),
            )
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

@Composable
private fun EmptyShelf(onImport: () -> Unit) {
    val context = LocalContext.current
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            Icons.AutoMirrored.Filled.LibraryBooks,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(72.dp),
        )
        Text(
            text = "书架空空如也",
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(top = 20.dp),
        )
        Text(
            text = "支持 TXT / EPUB / MOBI / PDF，长按可移出书架",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp, bottom = 28.dp),
        )
        TextButton(onClick = onImport) {
            Text("＋  导入第一本书")
        }
    }
}
