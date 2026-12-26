package io.github.fanqieyuedu.reader.ui.audio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import uniffi.reader_core.BookSummary

@Composable
fun ListenHubScreen(
    books: List<BookSummary>,
    audioState: AudioUiState,
    onListenBook: (BookSummary) -> Unit,
    onPickAudioFile: () -> Unit,
    onOpenAudioPlayer: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        Text(
            text = "听书中心",
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
        )

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Card(colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer)) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(text = "双引擎听书", fontWeight = FontWeight.SemiBold)
                        Text(
                            text = if (audioState.ttsReady) {
                                "系统 TTS 已就绪（检测到 ${audioState.availableVoices.size} 个中文音色）· Media3 ExoPlayer 音频流引擎已就绪。"
                            } else {
                                "正在初始化系统 TTS 引擎 · 仍可直接导入本地有声书音频。"
                            },
                            fontSize = 12.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            TextButton(
                                text = "导入本地有声书",
                                onClick = onPickAudioFile,
                                colors = ButtonDefaults.textButtonColorsPrimary(),
                            )
                            if (audioState.hasActiveSession) {
                                TextButton(text = "打开播放页", onClick = onOpenAudioPlayer)
                            }
                        }
                    }
                }
            }

            item {
                Text(
                    text = "书架一键开听",
                    fontSize = 13.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }

            if (books.isEmpty()) {
                item {
                    Card(colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer)) {
                        Text(
                            text = "书架暂无书籍，先在「书架」导入 TXT/EPUB 或载入示例书。",
                            fontSize = 13.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
            } else {
                items(books, key = { it.id }) { book ->
                    Card(colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer)) {
                        ArrowPreference(
                            title = book.title,
                            summary = "上次听至第 ${book.audioChapterIndex.toInt() + 1} 章 · 点击开始 TTS 朗读",
                            onClick = { onListenBook(book) },
                        )
                    }
                }
            }
        }
    }
}
