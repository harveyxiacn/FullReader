package com.fullreader.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fullreader.app.data.books.Book
import com.fullreader.app.ui.MainViewModel

@Composable
fun VoiceImportDialogs(model: MainViewModel, books: List<Book>, onListen: (Book) -> Unit) {
    val request by model.voiceRequest.collectAsStateWithLifecycle()
    val receipt by model.voiceReceipt.collectAsStateWithLifecycle()
    request?.let { batch ->
        var search by remember(batch) { mutableStateOf("") }
        val choices = remember(books, batch) {
            books.filter { !it.isSample && (batch.candidateIds.isEmpty() || it.id in batch.candidateIds) }
        }
        val filtered = remember(choices, search) {
            val key = search.trim()
            choices.filter { it.title.contains(key, true) || it.fileName.contains(key, true) || it.author.contains(key, true) }
        }
        AlertDialog(
            onDismissRequest = { model.chooseVoiceBook(null) },
            title = { Text("为配音包选择书籍") },
            text = {
                Column {
                    if (choices.isEmpty()) {
                        Text("请先将书籍加入书架，也可以同时选择一本书和对应的 .frvoice 配音包。")
                    } else {
                        Text("将按原文校验 ${batch.uris.size} 个配音包，只导入匹配的章节。")
                        if (choices.size > 5) {
                            OutlinedTextField(
                                value = search, onValueChange = { search = it }, singleLine = true,
                                placeholder = { Text("搜索书名、作者或文件名") },
                                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                            )
                        }
                        if (filtered.isEmpty()) Text("没有匹配的书籍", Modifier.padding(top = 12.dp))
                        LazyColumn(Modifier.heightIn(max = 310.dp)) {
                            items(filtered, key = { it.id }) { book ->
                                Column(Modifier.fillMaxWidth().clickable { model.chooseVoiceBook(book) }
                                    .padding(vertical = 12.dp)) {
                                    Text(book.title, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.titleSmall)
                                    Text(book.fileName, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { model.chooseVoiceBook(null) }) { Text(if (choices.isEmpty()) "知道了" else "取消") }
            },
        )
    }
    receipt?.let { result ->
        AlertDialog(
            onDismissRequest = { model.closeVoiceReceipt() },
            title = { Text(result.book.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = { Text(result.summary) },
            dismissButton = {
                if (result.chapter != null) TextButton(onClick = { model.closeVoiceReceipt() }) { Text("完成") }
            },
            confirmButton = {
                if (result.chapter == null) {
                    TextButton(onClick = { model.closeVoiceReceipt() }) { Text("知道了") }
                } else {
                    TextButton(onClick = { model.closeVoiceReceipt(onListen) }) {
                        Text(if (result.book.chapterCount == 1 || result.chapter == 0) "开始收听"
                              else "从第 ${result.chapter + 1} 章收听")
                    }
                }
            },
        )
    }
}
