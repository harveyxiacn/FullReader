package com.fullreader.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fullreader.app.tts.TtsSettings
import com.fullreader.app.ui.MainViewModel
import com.fullreader.app.ui.reader.VoiceMenu
import com.fullreader.app.ui.settings.SettingsStore

@Composable
fun SettingsScreen(viewModel: MainViewModel) {
    var reader by remember { mutableStateOf(SettingsStore.ReaderSettings()) }
    var tts by remember { mutableStateOf(TtsSettings()) }
    LaunchedEffect(Unit) { viewModel.readerSettings.collect { reader = it } }
    LaunchedEffect(Unit) { viewModel.ttsSettings.collect { tts = it } }
    val voices by viewModel.voices.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.discoverVoices() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("设置", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)

        SettingsCard("阅读") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("字号", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                OutlinedButton(
                    onClick = { viewModel.updateReaderSettings(reader.copy(fontSize = (reader.fontSize - 2).coerceAtLeast(12))) },
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                ) { Text("A−") }
                Text(
                    text = "${reader.fontSize}",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(0.6f),
                    textAlign = TextAlign.Center,
                )
                OutlinedButton(
                    onClick = { viewModel.updateReaderSettings(reader.copy(fontSize = (reader.fontSize + 2).coerceAtMost(30))) },
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                ) { Text("A＋") }
            }
            Text("行距", style = MaterialTheme.typography.bodyLarge)
            Slider(
                value = reader.lineHeight,
                onValueChange = { viewModel.updateReaderSettings(reader.copy(lineHeight = it)) },
                valueRange = 1.2f..2.2f,
            )
            Text("主题", style = MaterialTheme.typography.bodyLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsThemeChip("米黄", "paper", reader.theme) { viewModel.updateReaderSettings(reader.copy(theme = it)) }
                SettingsThemeChip("羊皮纸", "sepia", reader.theme) { viewModel.updateReaderSettings(reader.copy(theme = it)) }
                SettingsThemeChip("护眼绿", "green", reader.theme) { viewModel.updateReaderSettings(reader.copy(theme = it)) }
                SettingsThemeChip("夜间", "night", reader.theme) { viewModel.updateReaderSettings(reader.copy(theme = it)) }
            }
        }

        SettingsCard("朗读") {
            Text("语速  ${(tts.speed * 100).toInt()}%", style = MaterialTheme.typography.bodyLarge)
            Slider(
                value = tts.speed,
                onValueChange = { viewModel.updateTtsSettings(tts.copy(speed = it)) },
                valueRange = 0.5f..2.0f,
            )
            Text("音调  ${(tts.pitchBias * 100).toInt()}%", style = MaterialTheme.typography.bodyLarge)
            Slider(
                value = tts.pitchBias,
                onValueChange = { viewModel.updateTtsSettings(tts.copy(pitchBias = it)) },
                valueRange = 0.5f..1.6f,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("情感朗读", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Switch(
                    checked = tts.emotionEnabled,
                    onCheckedChange = { viewModel.updateTtsSettings(tts.copy(emotionEnabled = it)) },
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("分角色朗读", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Switch(
                    checked = tts.rolePlayEnabled,
                    onCheckedChange = { viewModel.updateTtsSettings(tts.copy(rolePlayEnabled = it)) },
                )
            }
            Spacer(Modifier.height(4.dp))
            VoiceMenu(
                label = "旁白音色",
                currentId = tts.narratorVoiceId,
                voices = voices,
                onPick = { viewModel.updateTtsSettings(tts.copy(narratorVoiceId = it)) },
            )
            val zhCount = voices.count { it.locale.startsWith("zh") }
            if (voices.isNotEmpty()) {
                Text(
                    text = "本机共发现 $zhCount 个中文语音（含普通话 / 粤语），在朗读面板可为每个角色单独指定。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        SettingsCard("关于") {
            Text("FullReader 全文阅读", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Text(
                "支持 TXT / EPUB / MOBI / PDF 阅读，情感化多角色朗读（普通话 / 粤语），四种阅读主题，书签与进度记忆。开源项目。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            Text("版本 v1.0.0", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SettingsCard(title: String, content: @Composable () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

@Composable
private fun SettingsThemeChip(label: String, value: String, current: String, onPick: (String) -> Unit) {
    FilterChip(selected = current == value, onClick = { onPick(value) }, label = { Text(label) })
}
