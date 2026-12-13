package com.fullreader.app.ui.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.fullreader.app.tts.Emotion
import com.fullreader.app.tts.studio.TrackPosition
import kotlinx.coroutines.launch

internal fun trackTime(ms: Int): String {
    val seconds = ms / 1000
    return if (seconds >= 3600) "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60)
    else "%d:%02d".format(seconds / 60, seconds % 60)
}

/** Uses the track's real time codes. Seeking keeps the current play/pause state. */
@Composable
internal fun StudioTranscript(
    position: TrackPosition,
    bookText: String,
    onSeek: (Int) -> Unit,
    onClose: () -> Unit,
) {
    val cues = position.pack.cues
    val current = position.pack.atTime(position.elapsedMs)
    var actor by remember { mutableStateOf<String?>(null) }
    val roles = remember(cues) {
        buildList<String?> {
            add(null)
            if (cues.any { it.speaker.isEmpty() }) add("")
            addAll(position.characters)
        }
    }
    val visible = remember(cues, actor) {
        cues.indices.filter { actor == null || cues[it].speaker == actor }
    }
    val state = rememberLazyListState()
    val filters = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // Keep the user's browsing position while playback continues. Only the
    // selected row follows the audio until the user asks to return to it.
    LaunchedEffect(actor, cues) {
        val index = visible.binarySearch(current)
        val nearest = if (index >= 0) index else (-index - 1).coerceAtMost(visible.lastIndex)
        if (nearest >= 0) state.scrollToItem((nearest - 1).coerceAtLeast(0))
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.padding(horizontal = 14.dp).widthIn(max = 560.dp).fillMaxWidth().fillMaxHeight(0.84f),
            color = MaterialTheme.colorScheme.surface,
            shape = MaterialTheme.shapes.extraLarge,
        ) {
            Column(modifier = Modifier.padding(vertical = 12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 18.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("本章台词", style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "关闭台词列表") }
                }
                LazyRow(state = filters, modifier = Modifier.padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(roles) { role ->
                        FilterChip(selected = actor == role, onClick = { actor = role },
                            label = {
                                Text(role?.ifBlank { "旁白" } ?: "全部", maxLines = 1,
                                    overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 168.dp))
                            })
                    }
                }
                LazyColumn(
                    state = state,
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    items(visible, key = { it }) { index ->
                        val cue = cues[index]
                        val playing = index == current
                        val name = cue.speaker.ifBlank { "旁白" } + if (cue.inferred) "（推测）" else ""
                        val mood = if (cue.emotion == Emotion.NEUTRAL) "" else " · ${cue.emotion.displayName}"
                        Surface(
                            onClick = { onSeek(cue.atMs) },
                            modifier = Modifier.fillMaxWidth().semantics { selected = playing },
                            shape = MaterialTheme.shapes.medium,
                            color = if (playing) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surface,
                        ) {
                            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text(name + mood, color = MaterialTheme.colorScheme.primary,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                    Text(trackTime(cue.atMs), style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Text(bookText.substring(cue.start, cue.end),
                                    style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("共 ${visible.size} 句", style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = {
                        actor = null
                        scope.launch {
                            filters.scrollToItem(0)
                            state.scrollToItem((current - 1).coerceAtLeast(0))
                        }
                    }) { Text("回到当前句") }
                }
            }
        }
    }
}
