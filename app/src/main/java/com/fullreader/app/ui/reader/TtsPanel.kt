package com.fullreader.app.ui.reader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Female
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Male
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fullreader.app.data.books.Book
import com.fullreader.app.tts.Gender
import com.fullreader.app.tts.RoleBadge
import com.fullreader.app.tts.TtsSettings
import com.fullreader.app.tts.TtsStatus
import com.fullreader.app.tts.TtsVoice
import com.fullreader.app.ui.components.BookCover
import java.io.File
import kotlin.math.abs

private data class PlaybackUi(
    val stateLabel: String,
    val actionLabel: String,
    val showPauseIcon: Boolean,
    val loading: Boolean = false,
)

private fun playbackUi(status: TtsStatus): PlaybackUi = when {
    status.preparing -> PlaybackUi("加载中", "正在准备朗读", showPauseIcon = false, loading = true)

    status.isPlaying -> PlaybackUi("播放中", "暂停朗读", showPauseIcon = true)
    status.isPaused -> PlaybackUi("已暂停", "继续朗读", showPauseIcon = false)
    status.error != null -> PlaybackUi("已停止", "重新朗读", showPauseIcon = false)
    status.isFinished -> PlaybackUi("已停止", "重新朗读", showPauseIcon = false)
    else -> PlaybackUi("已停止", "开始朗读", showPauseIcon = false)
}

/**
 * Compact always-visible bar while the reading-aloud service is active.
 *
 * Multi-role narration is otherwise invisible to the user, so the bar always
 * surfaces WHO is currently speaking ([TtsStatus.speaker]) and the detected
 * emotion, plus a thin progress bar and an optional sleep-timer badge.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TtsMiniBar(
    status: TtsStatus,
    onPlayPause: () -> Unit,
    onStop: () -> Unit,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val playback = playbackUi(status)
    Surface(
        tonalElevation = 2.dp,
        shadowElevation = 6.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            LinearProgressIndicator(
                progress = {
                    if (status.track != null && status.chapterCount == 1)
                        status.track.elapsedMs.toFloat() / status.track.durationMs
                    else status.positionInBook.coerceIn(0f, 1f)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onPlayPause,
                    modifier = Modifier.semantics { stateDescription = playback.stateLabel },
                ) {
                    Icon(
                        if (playback.showPauseIcon) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = playback.actionLabel,
                    )
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable(onClick = onExpand)
                        .padding(horizontal = 4.dp),
                ) {
                    // FlowRow instead of Row so a long speaker name + emotion +
                    // sleep badge wrap on narrow screens / large fonts instead
                    // of being clipped.
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = playback.stateLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        if (status.isPlaying || status.isPaused) {
                            SpeakerChip(status.speaker)
                            if (status.emotion.isNotBlank()) EmotionChip(status.emotion)
                        }
                        if (status.sleepRemainingSec >= 0 || status.sleepAtChapterEnd) {
                            SleepBadge(status.sleepRemainingSec, status.sleepAtChapterEnd)
                        }
                    }
                    Text(
                        text = status.currentText.ifBlank { status.title.ifBlank { "听书" } },
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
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
}

/** Fixed speed presets shown above the fine-grained slider, since speed is the
 *  single most-adjusted control while listening. */
private val SPEED_PRESETS = listOf("0.75×" to 0.75f, "1×" to 1.0f, "1.25×" to 1.25f, "1.5×" to 1.5f, "2×" to 2.0f)

/** Sleep-timer choices; 0 means "stop at the end of the current chapter". */
private val SLEEP_PRESETS = listOf("关闭" to -1, "15分" to 15, "30分" to 30, "60分" to 60, "章末" to 0)

/**
 * Full reading-aloud control sheet: transport, voice casting, speed / pitch,
 * sleep timer and behaviour switches.
 *
 * The whole sheet body scrolls, so every control stays reachable on small
 * screens, in landscape and with large fonts; the bottom navigation-bar inset
 * is applied outside the scroll container so the last row can always be
 * scrolled fully into view. Voice casting comes first because picking who
 * sounds like what is the main reason to open this panel; tuning sliders and
 * rarely-touched switches follow (the latter collapsed).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TtsPanelSheet(
    book: Book,
    bookText: String,
    visibleChapter: Int,
    cover: File?,
    settings: TtsSettings,
    studio: StudioFiles,
    onSeekTrack: (Int) -> Unit,
    onListenChapter: (Int) -> Unit,
    status: TtsStatus,
    voices: List<TtsVoice>,
    autoFollow: Boolean,
    onChange: (TtsSettings) -> Unit,
    onAutoFollow: (Boolean) -> Unit,
    onPlayPause: () -> Unit,
    onStop: () -> Unit,
    onSkipBack: () -> Unit,
    onSkipNext: () -> Unit,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onSleepTimer: (Int) -> Unit,
    onPreviewVoice: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val recorded = settings.playRecording && !status.trackUnavailable &&
        (studio.available || status.track != null)
    val displayStatus = status.forPlaybackSource(recorded, visibleChapter, autoFollow)
    val playback = playbackUi(displayStatus).let { ui ->
        if (recorded) ui.copy(actionLabel = ui.actionLabel.replace("朗读", "播放")) else ui
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                NowPlayingHeader(book, cover, displayStatus, playback, recorded, onPrevChapter, onNextChapter)
                if (settings.playRecording) {
                    displayStatus.nextRecordedChapter(studio.recorded)?.let { index ->
                        OutlinedButton(onClick = { onListenChapter(index) }, modifier = Modifier.fillMaxWidth()) {
                            Text("跳过未配音内容，收听第 ${index + 1} 章")
                        }
                    }
                }
                if (recorded && status.track != null && (status.isPlaying || status.isPaused)) {
                    StudioTimeline(status.track, bookText, onSeekTrack)
                }

                TransportControls(
                    playback = playback,
                    active = status.isPlaying || status.isPaused,
                    onPlayPause = onPlayPause,
                    onStop = onStop,
                    onSkipBack = onSkipBack,
                    onSkipNext = onSkipNext,
                )

                ReadingModeSelector(settings, status, recorded, onChange)
                if (settings.dramaMode && studio.available) {
                    PerformanceSwitch(settings.preferRecording, studio.sample, status.trackUnavailable,
                        status.track?.characters.orEmpty()) {
                        onChange(settings.copy(preferRecording = it))
                    }
                }

                if (!studio.sample) {
                    ExpandableSection(title = if (studio.available) "管理本章配音" else "制作本章配音") {
                        StudioTransferControls(studio, status.isPlaying || status.isPaused || status.preparing)
                    }
                }
                if (!recorded) {
                    VoiceCastingSection(
                        settings = settings,
                        status = status,
                        voices = voices,
                        onChange = onChange,
                        onPreviewVoice = { id ->
                            if (status.isPlaying) onPlayPause()
                            onPreviewVoice(id)
                        },
                    )
                }
                SpeedSection(settings = settings, onChange = onChange)

                if (!recorded) PitchSection(settings = settings, onChange = onChange)

                SleepTimerSection(status = status, onSleepTimer = onSleepTimer)

                // ---- rarely-touched behaviour switches, collapsed by default ----
                ExpandableSection(title = "更多设置") {
                    if (!settings.dramaMode) {
                        SwitchRow(
                            title = "情感朗读",
                            subtitle = "根据文本情绪调整语气与停顿",
                            checked = settings.emotionEnabled,
                            onCheckedChange = { onChange(settings.copy(emotionEnabled = it)) },
                        )
                        SwitchRow(
                            title = "分角色朗读",
                            subtitle = "为不同角色的对话自动切换音色",
                            checked = settings.rolePlayEnabled,
                            onCheckedChange = { onChange(settings.copy(rolePlayEnabled = it)) },
                        )
                    }
                    if (!recorded) SwitchRow(
                        title = "自动按性别配音",
                        subtitle = "根据角色性别自动挑选男声或女声",
                        checked = settings.autoGenderVoice,
                        onCheckedChange = { onChange(settings.copy(autoGenderVoice = it)) },
                    )
                    if (!recorded) SwitchRow(
                        title = "文本规范化",
                        subtitle = "将数字、符号等转换为更自然的读法",
                        checked = settings.normalizeText,
                        onCheckedChange = { onChange(settings.copy(normalizeText = it)) },
                    )
                    if (!recorded) SwitchRow(
                        title = "章节标题播报",
                        subtitle = "切换到新章节时先朗读章节标题",
                        checked = settings.announceChapter,
                        onCheckedChange = { onChange(settings.copy(announceChapter = it)) },
                    )
                    if (!recorded) SwitchRow(
                        title = "情感停顿",
                        subtitle = "在情绪转折处插入停顿，听感更自然",
                        checked = settings.prosodyPause,
                        onCheckedChange = { onChange(settings.copy(prosodyPause = it)) },
                    )
                    SwitchRow(
                        title = "朗读时自动翻页",
                        subtitle = "页面随朗读进度自动翻页",
                        checked = autoFollow,
                        onCheckedChange = onAutoFollow,
                    )
                }
            }
        }
    }
}

// ------------------------------------------------------------------ sections

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReadingModeSelector(
    settings: TtsSettings,
    status: TtsStatus,
    recorded: Boolean,
    onChange: (TtsSettings) -> Unit,
) {
    val drama = settings.dramaMode
    val cast = status.roles.map { status.roleVoices[it.roleKey] ?: status.narratorVoice }
    val shared = cast.any { it == status.narratorVoice || it == null } || cast.distinct().size < cast.size
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf("原文朗读", "广播剧").forEachIndexed { index, label ->
                val selected = drama == (index == 1)
                SegmentedButton(
                    selected = selected,
                    onClick = { if (!selected) onChange(settings.copy(dramaMode = index == 1)) },
                    shape = SegmentedButtonDefaults.itemShape(index, 2),
                ) { Text(label) }
            }
        }
        if (!recorded) Text(
            text = when {
                !drama -> "保留原文中的说话提示和动作描写。"
                shared -> "已开启分角色演绎。共用音色的角色会保留姓名提示。"
                else -> "分角色演绎。角色出场后，用语气代替重复的「某某说」。"
            },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

/** Now-playing summary: state label, speaker/emotion, chapter and current line. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NowPlayingHeader(
    book: Book,
    cover: File?,
    status: TtsStatus,
    playback: PlaybackUi,
    recorded: Boolean,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit,
) {
    val active = status.isPlaying || status.isPaused
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BookCover(book, cover, modifier = Modifier.width(80.dp), compact = true)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = book.title,
                    style = MaterialTheme.typography.titleLarge,
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = when {
                            status.isFinished -> "已读完"
                            active || playback.loading || status.error != null -> playback.stateLabel
                            book.isSample && recorded -> "旁白与两位角色 · AI 配音"
                            recorded -> "本章配音已就绪"
                            else -> "从当前位置朗读"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (active) {
                        SpeakerChip(status.speaker)
                        if (status.emotion.isNotBlank() && status.emotion != "平静") EmotionChip(status.emotion)
                        if (status.sleepRemainingSec >= 0 || status.sleepAtChapterEnd) {
                            SleepBadge(status.sleepRemainingSec, status.sleepAtChapterEnd)
                        }
                    }
                }
                Text(
                    text = when {
                        status.isFinished -> "本书已读完，可以从头再听。"
                        playback.loading -> "正在准备声音…"
                        active && status.currentText.isNotBlank() -> status.currentText
                        book.isSample -> "末班车开走后，长椅上的纸袋忽然动了动。"
                        else -> book.author.ifBlank { "点击播放，跟随声音阅读。" }
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    fontFamily = FontFamily.Serif,
                    color = MaterialTheme.colorScheme.onSurface,
                    minLines = 2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (status.chapterCount > 0 && active && (status.chapterCount > 1 || status.track == null)) {
            val chapter = status.chapterIndex.coerceIn(0, status.chapterCount - 1) + 1
            val progress = status.positionInBook.coerceIn(0f, 1f)
            val multi = status.chapterCount > 1
            val location = if (multi) "第 $chapter / ${status.chapterCount} 章" else ""
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (multi) IconButton(onClick = onPrevChapter, enabled = chapter > 1) {
                    Icon(Icons.Filled.FastRewind, contentDescription = "上一章")
                }
                Text(
                    text = listOf(location, "全书 ${(progress * 100).toInt()}%")
                        .filter { it.isNotBlank() }.joinToString("  ·  "),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                    textAlign = if (multi) TextAlign.Center else TextAlign.Start,
                )
                if (multi) IconButton(onClick = onNextChapter, enabled = chapter < status.chapterCount) {
                    Icon(Icons.Filled.FastForward, contentDescription = "下一章")
                }
            }
            if (status.track == null) LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).height(3.dp),
            )
        }
        if (status.error != null) {
            Text(
                text = status.error,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.error,
            )
            val context = androidx.compose.ui.platform.LocalContext.current
            if (!recorded) androidx.compose.material3.TextButton(onClick = {
                runCatching { context.startActivity(android.content.Intent("com.android.settings.TTS_SETTINGS")) }
                    .onFailure { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_SETTINGS)) }
            }) { Text("打开系统语音设置") }
        }
    }
}

/**
 * Chapter navigation stays next to the chapter number. Sentence navigation
 * and transport stay together even with large fonts or a narrow split view.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TransportControls(
    playback: PlaybackUi,
    active: Boolean,
    onPlayPause: () -> Unit,
    onStop: () -> Unit,
    onSkipBack: () -> Unit,
    onSkipNext: () -> Unit,
) {
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val scale = LocalDensity.current.fontScale
        val compact = maxWidth < (248 + 64 * scale).dp
        val iconOnly = maxWidth < (216 + 32 * scale).dp
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilledTonalIconButton(onClick = onSkipBack, enabled = active) {
                Icon(Icons.Filled.SkipPrevious, contentDescription = "上一句")
            }
            Button(
                onClick = onPlayPause,
                enabled = !playback.loading,
                contentPadding = PaddingValues(horizontal = if (compact) 12.dp else 22.dp, vertical = 10.dp),
                modifier = Modifier.semantics {
                    stateDescription = playback.stateLabel
                    if (compact) contentDescription = playback.actionLabel
                },
            ) {
                if (playback.loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = LocalContentColor.current,
                    )
                } else {
                    Icon(
                        imageVector = if (playback.showPauseIcon) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        // The visible Text below is the button's label, so the icon
                        // stays decorative and TalkBack does not say it twice.
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                }
                if (!iconOnly) {
                    Spacer(Modifier.width(6.dp))
                    val label = when {
                        !compact -> playback.actionLabel
                        playback.loading -> "准备中"
                        playback.actionLabel.startsWith("重新") -> "重播"
                        else -> playback.actionLabel.take(2)
                    }
                    Text(label, maxLines = 1)
                }
            }
            FilledTonalIconButton(onClick = onSkipNext, enabled = active) {
                Icon(Icons.Filled.SkipNext, contentDescription = "下一句")
            }
            FilledTonalIconButton(onClick = onStop, enabled = active || playback.loading) {
                Icon(Icons.Filled.Stop, contentDescription = "停止朗读")
            }
        }
    }
}

/**
 * Voice casting, shown before any tuning controls: the narrator voice and the
 * recognized characters' voice assignments are what users come here for.
 * [status.roles] is already the badge list maintained by the service, so the
 * rows disappear/appear as characters are discovered while listening.
 */
@Composable
private fun VoiceCastingSection(
    settings: TtsSettings,
    status: TtsStatus,
    voices: List<TtsVoice>,
    onChange: (TtsSettings) -> Unit,
    onPreviewVoice: (String) -> Unit,
) {
    val filledRoleKeys = status.roles.map { it.roleKey }.toSet()
    val unfilledSlots = (0 until settings.maxRoles).map { "R$it" }.filter { it !in filledRoleKeys }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("配音", style = MaterialTheme.typography.titleMedium)
        VoiceMenu(
            label = "旁白音色",
            currentId = settings.narratorVoiceId,
            automaticId = status.narratorVoice,
            voices = voices,
            onPick = { onChange(settings.copy(narratorVoiceId = it)) },
            onPreview = onPreviewVoice,
        )
        if (status.roles.isNotEmpty()) {
            Text(
                text = "已识别人物（${status.roles.size}）",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            status.roles.forEach { badge ->
                RoleVoiceRow(
                    badge = badge,
                    currentVoiceId = settings.roleVoiceIds[badge.roleKey],
                    automaticId = status.roleVoices[badge.roleKey] ?: status.narratorVoice,
                    voices = voices,
                    onPick = { id ->
                        val next = settings.roleVoiceIds.toMutableMap()
                        if (id == null) next.remove(badge.roleKey) else next[badge.roleKey] = id
                        onChange(settings.copy(roleVoiceIds = next))
                    },
                    onPreview = onPreviewVoice,
                )
            }
        } else {
            Text(
                text = "开始朗读后，识别到的人物会显示在这里，可为他们分别选择音色。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (unfilledSlots.isNotEmpty()) {
            ExpandableSection(title = "未分配角色（${unfilledSlots.size}）") {
                unfilledSlots.forEach { key ->
                    val slotNumber = (key.removePrefix("R").toIntOrNull() ?: 0) + 1
                    VoiceMenu(
                        label = "角色 $slotNumber",
                        currentId = settings.roleVoiceIds[key],
                        voices = voices,
                        onPick = { id ->
                            val next = settings.roleVoiceIds.toMutableMap()
                            if (id == null) next.remove(key) else next[key] = id
                            onChange(settings.copy(roleVoiceIds = next))
                        },
                        onPreview = onPreviewVoice,
                    )
                }
            }
        }
        if (voices.isNotEmpty()) {
            val zhCount = voices.count { it.locale.substringBefore('-') in setOf("zh", "cmn", "yue") }
            Text(
                text = "本机共发现 ${voices.size} 个语音（含 $zhCount 个中文语音）。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Speed: preset chips (most-adjusted control) plus a fine-grained slider. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SpeedSection(settings: TtsSettings, onChange: (TtsSettings) -> Unit) {
    var fine by remember { mutableStateOf(false) }
    var held by remember { mutableStateOf<Float?>(null) }
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("语速  ${((held ?: settings.speed) * 100).toInt()}%",
                style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            TextButton(onClick = { fine = !fine }) {
                Text(if (fine) "收起" else "微调")
                Icon(if (fine) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, contentDescription = null)
            }
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SPEED_PRESETS.forEach { (label, preset) ->
                FilterChip(
                    selected = abs(settings.speed - preset) < 0.01f,
                    onClick = { onChange(settings.copy(speed = preset)) },
                    label = { Text(label) },
                )
            }
        }
        if (fine) Slider(
            value = held ?: settings.speed,
            onValueChange = { held = it },
            onValueChangeFinished = {
                held?.let { onChange(settings.copy(speed = it)) }
                held = null
            },
            valueRange = 0.5f..2.0f,
            modifier = Modifier.semantics { contentDescription = "微调语速" },
        )
    }
}

/** Pitch bias, shown as a percentage of the engine default. */
@Composable
private fun PitchSection(settings: TtsSettings, onChange: (TtsSettings) -> Unit) {
    Column {
        Text("音调  ${(settings.pitchBias * 100).toInt()}%", style = MaterialTheme.typography.titleSmall)
        Slider(
            value = settings.pitchBias,
            onValueChange = { onChange(settings.copy(pitchBias = it)) },
            valueRange = 0.5f..1.6f,
        )
    }
}

/** Sleep timer presets plus the live countdown / chapter-end confirmation. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SleepTimerSection(status: TtsStatus, onSleepTimer: (Int) -> Unit) {
    Column {
        Text("定时关闭", style = MaterialTheme.typography.titleSmall)
        FlowRow(
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SLEEP_PRESETS.forEach { (label, minutes) ->
                FilterChip(
                    selected = status.sleepPresetMinutes == minutes,
                    onClick = { onSleepTimer(minutes) },
                    modifier = Modifier.semantics {
                        contentDescription = when (minutes) {
                            0 -> "本章读完后停止"
                            -1 -> "关闭定时"
                            else -> "${minutes} 分钟后停止"
                        }
                    },
                    enabled = status.isPlaying || status.isPaused,
                    label = { Text(label) },
                )
            }
        }
        if (status.sleepRemainingSec >= 0 || status.sleepAtChapterEnd) {
            Text(
                text = if (status.sleepAtChapterEnd) {
                    "将在本章读完后自动停止朗读"
                } else {
                    "将在 ${formatMmSs(status.sleepRemainingSec)} 后自动停止朗读"
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

/**
 * A dropdown that picks one voice for a role (null = 跟随系统). Voices are
 * grouped by locale so a long device voice list stays scannable, and an
 * optional preview button lets the user audition a voice before casting it.
 */
@Composable
fun VoiceMenu(
    label: String,
    currentId: String?,
    voices: List<TtsVoice>,
    onPick: (String?) -> Unit,
    onPreview: ((String) -> Unit)? = null,
    automaticId: String? = null,
) {
    var expanded by remember { mutableStateOf(false) }
    val current = voices.firstOrNull { it.id == currentId }
    val automatic = voices.firstOrNull { it.id == automaticId }
    Column {
        if (label.isNotBlank()) Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(bottom = 4.dp),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(
                onClick = { expanded = true },
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = current?.displayLabel ?: automatic?.let { "自动 · ${it.displayLabel}" } ?: "自动选择",
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Start,
                )
                Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
            }
            val selected = current ?: automatic
            if (onPreview != null && selected != null) {
                IconButton(onClick = { onPreview(selected.id) }) {
                    Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = "试听${label} ${selected.displayLabel}")
                }
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            DropdownMenuItem(
                text = { Text("自动选择") },
                onClick = { onPick(null); expanded = false },
            )
            // Group by locale label (普通话 / 粤语 / 国语 / English…), canonical
            // locales first so Mandarin voices are always the top group.
            val localePriority = listOf("普通话", "粤语（香港）", "粤语（澳门）", "国语（台湾）", "English (US)", "English (UK)")
            val grouped = voices.groupBy { TtsVoice.localeLabel(it.locale) }
            val orderedLocales = grouped.keys.sortedBy { key ->
                localePriority.indexOf(key).let { if (it < 0) Int.MAX_VALUE else it }
            }
            orderedLocales.forEach { localeLabel ->
                Text(
                    text = localeLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                )
                grouped[localeLabel].orEmpty().forEach { v ->
                    DropdownMenuItem(
                        text = { Text(v.displayLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        onClick = { onPick(v.id); expanded = false },
                        trailingIcon = if (onPreview != null) {
                            {
                                IconButton(onClick = { onPreview(v.id) }) {
                                    Icon(Icons.Filled.PlayArrow, contentDescription = "试听 ${v.displayLabel}")
                                }
                            }
                        } else null,
                    )
                }
            }
        }
    }
}

// ------------------------------------------------------------------ helpers

/** Small tinted chip showing who is speaking; falls back to 旁白 for narration. */
@Composable
private fun SpeakerChip(speaker: String, modifier: Modifier = Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = RoundedCornerShape(50),
        modifier = modifier,
    ) {
        Text(
            text = speaker.ifBlank { "旁白" },
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}

/** Small tinted chip showing the current emotion, e.g. 愤怒. */
@Composable
private fun EmotionChip(emotion: String, modifier: Modifier = Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        shape = RoundedCornerShape(50),
        modifier = modifier,
    ) {
        Text(
            text = emotion,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}

/** Small badge showing the sleep-timer countdown, e.g. 定时 05:30. */
@Composable
private fun SleepBadge(remainingSec: Int, atChapterEnd: Boolean, modifier: Modifier = Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        shape = RoundedCornerShape(50),
        modifier = modifier,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        ) {
            Icon(
                Icons.Filled.Bedtime,
                contentDescription = "定时朗读",
                modifier = Modifier.size(12.dp),
            )
            Spacer(Modifier.width(3.dp))
            Text(
                text = if (atChapterEnd) "本章读完" else "定时 ${formatMmSs(remainingSec)}",
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

/** A collapsible block used to keep the sheet from becoming a wall of controls. */
@Composable
private fun ExpandableSection(
    title: String,
    initiallyExpanded: Boolean = false,
    content: @Composable () -> Unit,
) {
    var expanded by remember { mutableStateOf(initiallyExpanded) }
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Icon(
                if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = if (expanded) "收起$title" else "展开$title",
            )
        }
        if (expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 4.dp)) {
                content()
            }
        }
    }
}

/** One switch with a natural-language explanation of what it does. */
@Composable
private fun SwitchRow(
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

/**
 * One recognized-character row: the real name, a gender icon, the line
 * count so far, and a [VoiceMenu] to cast a voice for that character. This
 * replaces the old anonymous 角色 1/2/3/4 slots.
 */
@Composable
private fun RoleVoiceRow(
    badge: RoleBadge,
    currentVoiceId: String?,
    automaticId: String?,
    voices: List<TtsVoice>,
    onPick: (String?) -> Unit,
    onPreview: ((String) -> Unit)?,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val (icon, desc) = when (badge.gender) {
                Gender.MALE -> Icons.Filled.Male to "男声角色"
                Gender.FEMALE -> Icons.Filled.Female to "女声角色"
                Gender.UNKNOWN -> Icons.Filled.Person to "性别未知角色"
            }
            Icon(
                icon,
                contentDescription = desc,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = badge.speaker,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 6.dp),
            )
            Text(
                text = "${badge.lineCount} 句",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        VoiceMenu(
            label = "",
            currentId = currentVoiceId,
            automaticId = automaticId,
            voices = voices,
            onPick = onPick,
            onPreview = onPreview,
        )
    }
}

/** Formats whole seconds as mm:ss for the sleep-timer countdown. */
private fun formatMmSs(totalSeconds: Int): String {
    val s = totalSeconds.coerceAtLeast(0)
    val m = s / 60
    val sec = s % 60
    return "%02d:%02d".format(m, sec)
}
