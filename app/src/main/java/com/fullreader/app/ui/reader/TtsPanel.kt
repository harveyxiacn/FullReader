package com.fullreader.app.ui.reader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fullreader.app.tts.TtsSettings
import com.fullreader.app.tts.TtsStatus
import com.fullreader.app.tts.TtsVoice

/** Compact always-visible bar while the reading-aloud service is active. */
@Composable
fun TtsMiniBar(
    status: TtsStatus,
    onPlayPause: () -> Unit,
    onStop: () -> Unit,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        tonalElevation = 2.dp,
        shadowElevation = 6.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onPlayPause) {
                Icon(
                    if (status.isPaused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                    contentDescription = if (status.isPaused) "继续朗读" else "暂停朗读",
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClick = onExpand)
                    .padding(horizontal = 4.dp),
            ) {
                Text(
                    text = when {
                        status.isPaused -> "已暂停"
                        status.isPlaying -> "正在朗读"
                        else -> "朗读"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = status.currentText.ifBlank { status.title.ifBlank { "听书" } },
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onExpand) {
                Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "展开朗读面板")
            }
            IconButton(onClick = onStop) {
                Icon(Icons.Filled.Close, contentDescription = "停止朗读")
            }
        }
    }
}

/** Full reading-aloud control sheet: transport, speed / pitch, voice roles. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TtsPanelSheet(
    settings: TtsSettings,
    status: TtsStatus,
    voices: List<TtsVoice>,
    autoFollow: Boolean,
    onChange: (TtsSettings) -> Unit,
    onAutoFollow: (Boolean) -> Unit,
    onPlayPause: () -> Unit,
    onStop: () -> Unit,
    onSkipBack: () -> Unit,
    onSkipNext: () -> Unit,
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
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "朗读控制",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = status.currentText.ifBlank { status.title },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(2f),
                )
            }

            // Transport
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalIconButton(onClick = onSkipBack) {
                    Icon(Icons.Filled.SkipPrevious, "上一句")
                }
                IconButton(onClick = onPlayPause, modifier = Modifier.size(56.dp)) {
                    Icon(
                        if (status.isPaused || !status.isPlaying) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                        contentDescription = if (status.isPaused) "继续" else "暂停",
                        modifier = Modifier.size(44.dp),
                    )
                }
                FilledTonalIconButton(onClick = onSkipNext) {
                    Icon(Icons.Filled.SkipNext, "下一句")
                }
                FilledTonalIconButton(onClick = onStop) {
                    Icon(Icons.Filled.Stop, "停止")
                }
            }

            Text("语速  ${(settings.speed * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
            Slider(
                value = settings.speed,
                onValueChange = { onChange(settings.copy(speed = it)) },
                valueRange = 0.5f..2.0f,
            )

            Text("音调  ${(settings.pitchBias * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
            Slider(
                value = settings.pitchBias,
                onValueChange = { onChange(settings.copy(pitchBias = it)) },
                valueRange = 0.5f..1.6f,
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("情感朗读", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Switch(
                    checked = settings.emotionEnabled,
                    onCheckedChange = { onChange(settings.copy(emotionEnabled = it)) },
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("分角色朗读", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Switch(
                    checked = settings.rolePlayEnabled,
                    onCheckedChange = { onChange(settings.copy(rolePlayEnabled = it)) },
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("朗读时自动翻页", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Switch(checked = autoFollow, onCheckedChange = onAutoFollow)
            }

            Text("音色", style = MaterialTheme.typography.titleSmall)
            VoiceMenu(
                label = "旁白",
                currentId = settings.narratorVoiceId,
                voices = voices,
                onPick = { onChange(settings.copy(narratorVoiceId = it)) },
            )
            // Role slots R0..Rn — assigned voices follow the corresponding role key.
            for (i in 0 until settings.maxRoles) {
                val key = "R$i"
                VoiceMenu(
                    label = "角色 ${i + 1}",
                    currentId = settings.roleVoiceIds[key],
                    voices = voices,
                    onPick = { id ->
                        val next = settings.roleVoiceIds.toMutableMap()
                        if (id == null) next.remove(key) else next[key] = id
                        onChange(settings.copy(roleVoiceIds = next))
                    },
                )
            }

            val zhCount = voices.count { it.locale.startsWith("zh") }
            if (voices.isNotEmpty()) {
                Text(
                    text = "发现 $zhCount 个中文语音（含普通话 / 粤语）。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** A dropdown that picks one voice for a role (null = 跟随系统). */
@Composable
fun VoiceMenu(
    label: String,
    currentId: String?,
    voices: List<TtsVoice>,
    onPick: (String?) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val current = voices.firstOrNull { it.id == currentId }
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(bottom = 4.dp),
        )
        OutlinedButton(
            onClick = { expanded = true },
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = current?.displayName ?: "跟随系统",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.Start,
            )
            Icon(Icons.Filled.ArrowDropDown, null)
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            DropdownMenuItem(
                text = { Text("跟随系统") },
                onClick = { onPick(null); expanded = false },
            )
            voices.forEach { v ->
                DropdownMenuItem(
                    text = {
                        Text(v.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                    onClick = { onPick(v.id); expanded = false },
                )
            }
        }
    }
}
