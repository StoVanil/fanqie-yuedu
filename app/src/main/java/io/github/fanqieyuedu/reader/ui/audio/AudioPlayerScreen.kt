package io.github.fanqieyuedu.reader.ui.audio

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.icon.extended.ChevronBackward
import top.yukonga.miuix.kmp.icon.extended.ChevronForward
import top.yukonga.miuix.kmp.icon.extended.Pause
import top.yukonga.miuix.kmp.icon.extended.Play
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun AudioPlayerScreen(
    state: AudioUiState,
    coordinator: AudioCoordinator,
    onBackToReader: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    BackHandler(onBack = onDismiss)
    var showTimerSheet by remember { mutableStateOf(false) }
    var showVoiceSheet by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MiuixTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onDismiss) {
                Icon(MiuixIcons.Back, contentDescription = "返回")
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (state.mode == AudioEngineMode.EXO_MEDIA) state.mediaTitle else state.bookTitle,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = state.chapterTitle.ifBlank { state.mode.label },
                    fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                )
            }
            if (onBackToReader != null && state.mode == AudioEngineMode.SYSTEM_TTS && state.bookId != null) {
                TextButton(text = "回正文", onClick = onBackToReader)
            }
        }

        if (state.statusMessage != null) {
            Text(
                text = state.statusMessage,
                color = MiuixTheme.colorScheme.primary,
                fontSize = 12.sp,
                modifier = Modifier.padding(vertical = 4.dp),
            )
        }

        // Center transcript / audio progress panel
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(vertical = 8.dp),
            colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer),
        ) {
            if (state.mode == AudioEngineMode.SYSTEM_TTS) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    itemsIndexed(state.sentences) { idx, sentence ->
                        val active = idx == state.currentSentenceIndex
                        Text(
                            text = sentence.text,
                            fontSize = if (active) 18.sp else 15.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (active) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    coordinator.skipSentence(idx - state.currentSentenceIndex)
                                }
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                        )
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = state.mediaTitle.ifBlank { "音频流播放中" },
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(16.dp))
                    val maxMs = state.mediaDurationMs.coerceAtLeast(1L).toFloat()
                    Slider(
                        value = state.mediaPositionMs.toFloat().coerceIn(0f, maxMs),
                        onValueChange = { coordinator.seekMediaTo(it.toLong()) },
                        valueRange = 0f..maxMs,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(formatDuration(state.mediaPositionMs), fontSize = 12.sp)
                        Text(formatDuration(state.mediaDurationMs), fontSize = 12.sp)
                    }
                }
            }
        }

        // Speed slider
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("语速", fontSize = 13.sp)
            Slider(
                value = state.speechRate,
                onValueChange = { coordinator.setSpeechRate(it) },
                valueRange = 0.5f..2.5f,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp),
            )
            Text(String.format("%.2fx", state.speechRate), fontSize = 13.sp, color = MiuixTheme.colorScheme.primary)
        }

        // Transport controls
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = {
                    if (state.mode == AudioEngineMode.SYSTEM_TTS) coordinator.skipSentence(-1)
                    else coordinator.seekMediaTo(state.mediaPositionMs - 15_000L)
                },
            ) {
                Icon(MiuixIcons.ChevronBackward, contentDescription = "上一句", modifier = Modifier.size(28.dp))
            }
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(32.dp))
                    .background(MiuixTheme.colorScheme.primary)
                    .clickable { coordinator.togglePlayPause() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (state.isPlaying) MiuixIcons.Pause else MiuixIcons.Play,
                    contentDescription = if (state.isPlaying) "暂停" else "播放",
                    tint = MiuixTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(30.dp),
                )
            }
            IconButton(
                onClick = {
                    if (state.mode == AudioEngineMode.SYSTEM_TTS) coordinator.skipSentence(1)
                    else coordinator.seekMediaTo(state.mediaPositionMs + 15_000L)
                },
            ) {
                Icon(MiuixIcons.ChevronForward, contentDescription = "下一句", modifier = Modifier.size(28.dp))
            }
        }

        // Secondary actions
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 16.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            if (state.mode == AudioEngineMode.SYSTEM_TTS) {
                TextButton(text = "上一章", onClick = { coordinator.skipChapter(-1) })
                TextButton(text = "下一章", onClick = { coordinator.skipChapter(1) })
                TextButton(text = "音色", onClick = { showVoiceSheet = true })
            }
            val timerLabel = when {
                state.sleepTimer == SleepTimerOption.OFF -> "定时"
                state.remainingSleepSeconds < 0 -> "本章止"
                else -> "${(state.remainingSleepSeconds + 59) / 60}m"
            }
            TextButton(text = timerLabel, onClick = { showTimerSheet = true })
        }
    }

    OverlayBottomSheet(
        show = showTimerSheet,
        title = "睡眠定时",
        onDismissRequest = { showTimerSheet = false },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SleepTimerOption.entries.forEach { opt ->
                TextButton(
                    text = opt.label,
                    onClick = {
                        coordinator.setSleepTimer(opt)
                        showTimerSheet = false
                    },
                    colors = if (state.sleepTimer == opt) ButtonDefaults.textButtonColorsPrimary() else ButtonDefaults.textButtonColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    OverlayBottomSheet(
        show = showVoiceSheet,
        title = "选择朗读音色",
        onDismissRequest = { showVoiceSheet = false },
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .height(340.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (state.availableVoices.isEmpty()) {
                item {
                    Text(
                        text = "当前设备未检测到可选中文 TTS 音色，将使用系统默认语音。",
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            } else {
                itemsIndexed(state.availableVoices) { _, voice ->
                    TextButton(
                        text = voice,
                        onClick = {
                            coordinator.selectVoice(voice)
                            showVoiceSheet = false
                        },
                        colors = if (state.selectedVoiceName == voice) ButtonDefaults.textButtonColorsPrimary() else ButtonDefaults.textButtonColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

private fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val m = totalSec / 60
    val s = totalSec % 60
    return String.format("%02d:%02d", m, s)
}
