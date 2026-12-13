package com.fullreader.app.ui.screens

import androidx.compose.ui.res.stringResource
import com.fullreader.app.R
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fullreader.app.BuildConfig
import com.fullreader.app.tts.TtsSettings
import com.fullreader.app.tts.TtsVoice
import com.fullreader.app.ui.MainViewModel
import com.fullreader.app.ui.reader.VoiceMenu
import com.fullreader.app.ui.settings.SettingsStore
import com.fullreader.app.ui.theme.ReaderPalette
import com.fullreader.app.ui.theme.ReaderThemes
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Settings screen: grouped cards for 阅读 / 朗读 / 关于, each row hoisting its
 * value straight from [MainViewModel] so nothing here holds its own copy of
 * the settings that could drift out of sync while scrolling or navigating away.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(viewModel: MainViewModel) {
    val reader by viewModel.readerSettings.collectAsStateWithLifecycle(
        initialValue = SettingsStore.ReaderSettings(),
    )
    val tts by viewModel.ttsSettings.collectAsStateWithLifecycle(initialValue = TtsSettings())
    val voices by viewModel.voices.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.discoverVoices() }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Text(stringResource(R.string.settings), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        }
        item {
            ReadingSettingsCard(reader = reader, onChange = viewModel::updateReaderSettings)
        }
        item {
            TtsSettingsCard(tts = tts, voices = voices, onChange = viewModel::updateTtsSettings)
        }
        item {
            AboutCard()
        }
    }
}

// --------------------------------------------------------------------- 阅读

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReadingSettingsCard(
    reader: SettingsStore.ReaderSettings,
    onChange: (SettingsStore.ReaderSettings) -> Unit,
) {
    SettingsCard(stringResource(R.string.reader)) {
        SettingGroup("字号", "调整正文文字的大小") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(
                    onClick = { onChange(reader.copy(fontSize = (reader.fontSize - 2).coerceAtLeast(12))) },
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                ) { Text("A−") }
                Text(
                    text = "${reader.fontSize}",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                )
                OutlinedButton(
                    onClick = { onChange(reader.copy(fontSize = (reader.fontSize + 2).coerceAtMost(30))) },
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                ) { Text("A＋") }
            }
        }

        SettingGroup("行距", "调整每行文字之间的垂直间距") {
            Slider(
                value = reader.lineHeight,
                onValueChange = { onChange(reader.copy(lineHeight = it)) },
                valueRange = 1.2f..2.2f,
            )
        }

        SettingGroup("字体", "选择正文使用的字体样式") {
            FontFamilyRow(current = reader.fontFamily, onPick = { onChange(reader.copy(fontFamily = it)) })
        }

        SettingGroup("主题", "选择阅读页面的配色风格，深色主题下整个应用界面也会跟随变暗") {
            ThemeSwatchRow(current = reader.theme, onPick = { onChange(reader.copy(theme = it)) })
        }

        SettingGroup("翻页方式", "选择翻到下一页时的动画效果") {
            PageModeRow(current = reader.pageMode, onPick = { onChange(reader.copy(pageMode = it)) })
        }

        SettingGroup("左右边距", "调整页面左右两侧的留白宽度") {
            Slider(
                value = reader.marginH.toFloat(),
                onValueChange = { onChange(reader.copy(marginH = it.roundToInt())) },
                valueRange = 8f..48f,
            )
        }

        SettingGroup("上下边距", "调整页面上下两侧的留白高度") {
            Slider(
                value = reader.marginV.toFloat(),
                onValueChange = { onChange(reader.copy(marginV = it.roundToInt())) },
                valueRange = 8f..64f,
            )
        }

        SettingGroup("段间距", "调整段落之间的额外间距") {
            Slider(
                value = reader.paragraphSpacing,
                onValueChange = { onChange(reader.copy(paragraphSpacing = it)) },
                valueRange = 0f..1.2f,
            )
        }

        SwitchSetting(
            title = "首行缩进",
            subtitle = "每段开头空两格，符合中文排版习惯",
            checked = reader.firstLineIndent,
            onCheckedChange = { onChange(reader.copy(firstLineIndent = it)) },
        )
        SwitchSetting(
            title = "加粗",
            subtitle = "正文文字加粗显示，适合视力较弱的读者",
            checked = reader.bold,
            onCheckedChange = { onChange(reader.copy(bold = it)) },
        )
        SwitchSetting(
            title = "阅读时屏幕常亮",
            subtitle = "停留在阅读页面时屏幕不会自动熄灭",
            checked = reader.keepScreenOn,
            onCheckedChange = { onChange(reader.copy(keepScreenOn = it)) },
        )
        SwitchSetting(
            title = "全屏沉浸",
            subtitle = "阅读时隐藏状态栏与导航栏，获得更沉浸的阅读体验",
            checked = reader.fullscreen,
            onCheckedChange = { onChange(reader.copy(fullscreen = it)) },
        )
        SwitchSetting(
            title = "音量键翻页",
            subtitle = "按音量上 / 下键即可翻到上一页或下一页",
            checked = reader.volumeKeyTurn,
            onCheckedChange = { onChange(reader.copy(volumeKeyTurn = it)) },
        )
        SwitchSetting(
            title = "显示底部信息栏",
            subtitle = "在页面底部显示页码、时间等信息",
            checked = reader.showFooter,
            onCheckedChange = { onChange(reader.copy(showFooter = it)) },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FontFamilyRow(current: String, onPick: (String) -> Unit) {
    val options = listOf("serif" to "衬线", "sans" to "无衬线", "system" to "系统默认")
    SingleChoiceSegmentedButtonRow(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
    ) {
        options.forEachIndexed { index, (value, label) ->
            SegmentedButton(
                selected = current == value,
                onClick = { onPick(value) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                label = { Text(label) },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PageModeRow(current: String, onPick: (String) -> Unit) {
    val options = listOf(
        "curl" to "仿真",
        "cover" to "覆盖",
        "slide" to "平移",
        "none" to "无动画",
        "scroll" to "上下滚动",
    )
    SingleChoiceSegmentedButtonRow(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
    ) {
        options.forEachIndexed { index, (value, label) ->
            SegmentedButton(
                selected = current == value,
                onClick = { onPick(value) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                label = { Text(label, maxLines = 1) },
            )
        }
    }
}

/** A row of colour swatches, one per [ReaderThemes.All] entry, in place of a plain [FilterChip]. */
@Composable
private fun ThemeSwatchRow(current: String, onPick: (String) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ReaderThemes.All.forEach { theme ->
            ThemeSwatch(theme = theme, selected = current == theme.key, onClick = { onPick(theme.key) })
        }
    }
}

@Composable
private fun ThemeSwatch(theme: ReaderPalette, selected: Boolean, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .widthIn(min = 48.dp)
            .clip(MaterialTheme.shapes.small)
            .clickable(onClickLabel = "${theme.label} 主题", onClick = onClick)
            .padding(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(theme.background)
                .border(
                    width = if (selected) 3.dp else 1.dp,
                    color = if (selected) theme.accent else MaterialTheme.colorScheme.outlineVariant,
                    shape = CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(theme.accent),
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = theme.label,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// --------------------------------------------------------------------- 朗读

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TtsSettingsCard(
    tts: TtsSettings,
    voices: List<TtsVoice>,
    onChange: (TtsSettings) -> Unit,
) {
    SettingsCard("朗读") {
        SettingGroup("语速  ${(tts.speed * 100).toInt()}%", "朗读的语速快慢，可选常用档位，也可用滑块微调") {
            SpeedPresetRow(current = tts.speed, onPick = { onChange(tts.copy(speed = it)) })
            Slider(
                value = tts.speed,
                onValueChange = { onChange(tts.copy(speed = it)) },
                valueRange = 0.5f..2.0f,
            )
        }

        SettingGroup("音调  ${(tts.pitchBias * 100).toInt()}%", "朗读声音的音高，数值越大声音越尖细") {
            Slider(
                value = tts.pitchBias,
                onValueChange = { onChange(tts.copy(pitchBias = it)) },
                valueRange = 0.5f..1.6f,
            )
        }

        SwitchSetting(
            title = "情感朗读",
            subtitle = "根据文字情绪自动调整语气、语速与停顿",
            checked = tts.emotionEnabled,
            onCheckedChange = { onChange(tts.copy(emotionEnabled = it)) },
        )
        SwitchSetting(
            title = "分角色朗读",
            subtitle = "识别对话内容，为不同角色分配不同音色",
            checked = tts.rolePlayEnabled,
            onCheckedChange = { onChange(tts.copy(rolePlayEnabled = it)) },
        )
        SwitchSetting(
            title = "自动按性别配音",
            subtitle = "根据角色的推断性别自动选用男声或女声",
            checked = tts.autoGenderVoice,
            onCheckedChange = { onChange(tts.copy(autoGenderVoice = it)) },
        )
        SwitchSetting(
            title = "文本规范化",
            subtitle = "朗读前把数字、符号等转换成更自然的读法",
            checked = tts.normalizeText,
            onCheckedChange = { onChange(tts.copy(normalizeText = it)) },
        )
        SwitchSetting(
            title = "章节标题播报",
            subtitle = "进入新章节时先朗读一遍章节标题",
            checked = tts.announceChapter,
            onCheckedChange = { onChange(tts.copy(announceChapter = it)) },
        )
        SwitchSetting(
            title = "情感停顿",
            subtitle = "根据情绪在句子之间插入停顿，听感更自然",
            checked = tts.prosodyPause,
            onCheckedChange = { onChange(tts.copy(prosodyPause = it)) },
        )

        SettingGroup("最多角色数", "分角色朗读时最多同时使用的角色音色数量") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(
                    onClick = { onChange(tts.copy(maxRoles = (tts.maxRoles - 1).coerceAtLeast(2))) },
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                ) { Text("−") }
                Text(
                    text = "${tts.maxRoles}",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                )
                OutlinedButton(
                    onClick = { onChange(tts.copy(maxRoles = (tts.maxRoles + 1).coerceAtMost(6))) },
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                ) { Text("＋") }
            }
        }

        Spacer(Modifier.height(2.dp))
        VoiceMenu(
            label = "旁白音色",
            currentId = tts.narratorVoiceId,
            voices = voices,
            onPick = { onChange(tts.copy(narratorVoiceId = it)) },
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
}

@Composable
private fun SpeedPresetRow(current: Float, onPick: (Float) -> Unit) {
    val presets = listOf(0.75f to "0.75×", 1.0f to "1.0×", 1.25f to "1.25×", 1.5f to "1.5×", 2.0f to "2.0×")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        presets.forEach { (preset, label) ->
            FilterChip(
                selected = abs(current - preset) < 0.01f,
                onClick = { onPick(preset) },
                label = { Text(label) },
            )
        }
    }
}

// --------------------------------------------------------------------- 关于

@Composable
private fun AboutCard() {
    val browser = LocalUriHandler.current
    val context = LocalContext.current
    fun openGuide(path: String) {
        try {
            browser.openUri("https://github.com/harveyxiacn/FullReader/$path")
        } catch (_: IllegalArgumentException) {
            android.widget.Toast.makeText(context, "无法打开链接，请检查浏览器", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    SettingsCard("关于") {
        Text("FullReader 全文阅读  v${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleMedium)
        Text(
            "支持 TXT、EPUB、MOBI、AZW3 和 PDF。可用系统语音朗读，也可在电脑上制作多角色配音，再导入手机离线收听。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(onClick = { openGuide("blob/main/tools/studio/README.md") }, modifier = Modifier.fillMaxWidth()) {
            Text("Windows 配音台使用说明")
        }
        OutlinedButton(onClick = { openGuide("releases/latest") }, modifier = Modifier.fillMaxWidth()) {
            Text("在 GitHub 查看最新版本")
        }
    }
}

// ----------------------------------------------------------------- Shared

@Composable
private fun SettingsCard(title: String, content: @Composable () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

/** A titled control with a one-line grey explainer beneath, wrapping whatever [content] provides. */
@Composable
private fun SettingGroup(title: String, subtitle: String, content: @Composable () -> Unit) {
    Column {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(6.dp))
        content()
    }
}

/** A title + explainer + [Switch] row, at least 48dp tall to stay a comfortable touch target. */
@Composable
private fun SwitchSetting(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
