package com.fullreader.app.ui.reader

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.fullreader.app.data.books.Book
import com.fullreader.app.data.format.ParsedBook
import com.fullreader.app.tts.studio.StudioScript
import com.fullreader.app.tts.studio.StudioStore
import com.fullreader.app.tts.studio.TrackPosition
import com.fullreader.app.ui.settings.SettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class StudioFiles(
    val available: Boolean,
    val recorded: Set<Int>,
    val sample: Boolean,
    val busy: Boolean,
    val importing: String?,
    val export: () -> Unit,
    val install: () -> Unit,
    val remove: () -> Unit,
)

@Composable
fun rememberStudioFiles(
    book: Book,
    parsed: ParsedBook?,
    chapter: Int,
    settings: SettingsStore,
    onInstalled: (Int) -> Unit,
): StudioFiles {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { StudioStore(context.applicationContext) }
    var revision by remember(book.id) { mutableIntStateOf(0) }
    var recorded by remember(book.id) { mutableStateOf<Set<Int>>(if (book.isSample) setOf(0) else emptySet()) }
    var busy by remember { mutableStateOf(false) }
    var importing by remember(book.id) { mutableStateOf<String?>(null) }
    var importResult by remember(book.id) { mutableStateOf<String?>(null) }
    var exportChapter by rememberSaveable(book.id) { mutableIntStateOf(chapter) }
    var confirmRemove by remember(book.id, chapter) { mutableStateOf(false) }
    LaunchedEffect(book.id, revision) {
        recorded = withContext(Dispatchers.IO) { store.recordedChapters(book) }
    }

    fun message(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    fun transfer(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                message(if (error is IllegalArgumentException || error is IllegalStateException)
                    error.message ?: "配音文件不可用" else "无法读取或保存文件，请检查配音包和存储空间")
            } finally {
                importing = null
                busy = false
            }
        }
    }

    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) transfer {
            withContext(Dispatchers.IO) {
                val script = StudioScript.export(parsed ?: error("请等待正文加载完成"), exportChapter,
                    settings.loadCast(book.id), settings.loadActors(book.id))
                val stream = context.contentResolver.openOutputStream(uri, "wt") ?: error("无法写入脚本")
                stream.bufferedWriter(Charsets.UTF_8).use { it.write(script.toString(2)) }
                settings.rememberActors(book.id, StudioScript.actorAssignments(script))
            }
            message("脚本已保存，可用电脑上的 FullReader 配音台制作音轨")
        }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) transfer {
            val source = parsed ?: error("请等待正文加载完成")
            val result = store.installAll(uris, book, source) { i, total ->
                importing = "正在校验配音包  ${i + 1} / $total"
            }
            if (result.chapters.isNotEmpty()) {
                settings.rememberActors(book.id, result.actors)
                revision++
                onInstalled(if (chapter in result.chapters) chapter else result.chapters.min())
            }
            if (result.issues.isEmpty()) message(result.summary()) else importResult = result.summary()
        }
    }
    importResult?.let { result ->
        AlertDialog(
            onDismissRequest = { importResult = null },
            title = { Text("配音导入结果") },
            text = { Text(result) },
            confirmButton = { TextButton(onClick = { importResult = null }) { Text("知道了") } },
        )
    }
    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("移除本章配音？") },
            text = { Text("书籍和原始配音包会保留，之后可以重新导入。") },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("取消") } },
            confirmButton = {
                TextButton(onClick = {
                    confirmRemove = false
                    transfer {
                        withContext(Dispatchers.IO) { store.removeChapter(book.id, chapter) }
                        revision++
                        message("已移除本章配音")
                    }
                }) { Text("移除") }
            },
        )
    }
    return StudioFiles(
        chapter in recorded, recorded, book.isSample, busy, importing,
        export = {
            exportChapter = chapter
            save.launch("FullReader-第${chapter + 1}章.json")
        },
        install = { open.launch(arrayOf("*/*")) },
        remove = { confirmRemove = true },
    )
}

@Composable
fun PerformanceSwitch(
    enabled: Boolean, sample: Boolean, unavailable: Boolean, actors: List<String>, onToggle: (Boolean) -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = if (enabled) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.toggleable(enabled, role = Role.Switch, onValueChange = onToggle).padding(14.dp),
        ) {
            Icon(Icons.Filled.GraphicEq, contentDescription = null)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("演绎音轨", style = MaterialTheme.typography.titleMedium)
                Text(
                    when {
                        !enabled -> "当前使用系统朗读，可自由搭配音色"
                        unavailable -> "本章音轨不可用，已改用系统朗读。停止后可重新导入。"
                        sample -> "内置 AI 配音 · 离线播放"
                        actors.isNotEmpty() -> "离线配音 · 旁白、" +
                            actors.take(3).joinToString("、") { it.take(12) } + if (actors.size > 3) "等" else ""
                        else -> "本章 AI 配音已就绪 · 离线播放"
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Switch(checked = enabled, onCheckedChange = null)
        }
    }
}

@Composable
fun StudioTimeline(position: TrackPosition, bookText: String, onSeek: (Int) -> Unit) {
    var adjusting by remember(position.pack) { mutableStateOf<Float?>(null) }
    var showLines by remember(position.pack) { mutableStateOf(false) }
    val ms = adjusting?.toInt() ?: position.elapsedMs
    Column(Modifier.fillMaxWidth()) {
        Slider(
            value = ms.toFloat(),
            onValueChange = { adjusting = it },
            onValueChangeFinished = {
                adjusting?.let { onSeek(it.toInt()) }
                adjusting = null
            },
            valueRange = 0f..position.durationMs.toFloat(),
            modifier = Modifier.semantics { contentDescription = "本章演绎进度" },
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            Text(trackTime(ms), style = MaterialTheme.typography.labelMedium)
            TextButton(onClick = { showLines = true }) {
                Icon(Icons.AutoMirrored.Filled.List, contentDescription = null)
                Text("台词 ${position.pack.atTime(ms) + 1}/${position.pack.cues.size}",
                    modifier = Modifier.padding(start = 4.dp))
            }
            Text(trackTime(position.durationMs), style = MaterialTheme.typography.labelMedium)
        }
    }
    if (showLines) StudioTranscript(position, bookText,
        onSeek = { onSeek(it); showLines = false }, onClose = { showLines = false })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudioTransferControls(files: StudioFiles, active: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "电脑上的 FullReader 配音台可直接打开同一本书，或读取手机导出的本章脚本。生成 .frvoice 后可一次导入多章。",
            style = MaterialTheme.typography.bodySmall,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = files.export, enabled = !files.busy) { Text("导出脚本") }
            if (!files.sample) {
                OutlinedButton(onClick = files.install, enabled = !files.busy && !active) { Text("导入配音包") }
                if (files.available) TextButton(onClick = files.remove, enabled = !files.busy && !active) {
                    Text("移除本章配音")
                }
            }
        }
        if (files.busy) {
            files.importing?.let { Text(it, style = MaterialTheme.typography.labelSmall) }
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        if (active && !files.sample) Text("停止朗读后可导入或移除配音。", style = MaterialTheme.typography.labelSmall)
    }
}
