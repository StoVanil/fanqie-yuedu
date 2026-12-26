package io.github.fanqieyuedu.reader.ui.reader

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.fanqieyuedu.reader.ui.audio.ActiveSpeechSpan
import io.github.fanqieyuedu.reader.ui.reader.engine.PaperTheme
import io.github.fanqieyuedu.reader.ui.reader.engine.ReaderSettings
import io.github.fanqieyuedu.reader.ui.reader.engine.TextPage
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Text
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ReaderPageSurface(
    page: TextPage?,
    bookId: String,
    settings: ReaderSettings,
    activeSpeech: ActiveSpeechSpan?,
    onContentSizeChanged: (widthPx: Int, heightPx: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val theme: PaperTheme = settings.effectiveTheme()
    val density = LocalDensity.current
    val bgColor = Color(theme.backgroundColor)
    val secondaryColor = Color(theme.secondaryTextColor)

    var clockText by remember { mutableStateOf(formatClock()) }
    LaunchedEffect(Unit) {
        while (true) {
            clockText = formatClock()
            delay(30_000L)
        }
    }

    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    LaunchedEffect(viewportSize) {
        if (viewportSize.width > 0 && viewportSize.height > 0) {
            onContentSizeChanged(viewportSize.width, viewportSize.height)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(bgColor)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(
                horizontal = settings.horizontalPaddingDp.dp,
                vertical = settings.verticalPaddingDp.dp,
            ),
    ) {
        // Minimal header: chapter title (matching shuchao's calm header)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = page?.chapterTitle.orEmpty(),
                color = secondaryColor,
                fontSize = 11.sp,
                maxLines = 1,
            )
            if (settings.eInkMode) {
                Text(
                    text = "墨水屏",
                    color = secondaryColor,
                    fontSize = 10.sp,
                )
            }
        }

        // Main StaticLayout canvas region
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .onSizeChanged { viewportSize = it },
        ) {
            if (page != null) {
                val speechMatch = activeSpeech?.takeIf {
                    it.bookId == bookId && it.chapterIndex == page.chapterIndex
                }
                val hStart = speechMatch?.charStart ?: -1
                val hEnd = speechMatch?.charEnd ?: -1
                val hColor = theme.highlightColor

                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawIntoCanvas { canvas ->
                        page.layout.drawPage(
                            canvas = canvas.nativeCanvas,
                            pageIndex = page.pageIndex,
                            highlightStart = hStart,
                            highlightEnd = hEnd,
                            highlightColor = hColor,
                        )
                    }
                }
            }
        }

        // Minimal footer: clock on left, chapter & estimated global page on right
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = clockText,
                color = secondaryColor,
                fontSize = 11.sp,
            )
            val footerRight = if (page != null) {
                val pct = (page.progressFraction * 100f).toInt()
                "${page.pageIndex + 1}/${page.pageCountInChapter}  ·  ${pct}%"
            } else {
                ""
            }
            Text(
                text = footerRight,
                color = secondaryColor,
                fontSize = 11.sp,
            )
        }
    }

    // Touch density so recomposition tracks density changes cleanly
    @Suppress("UNUSED_EXPRESSION")
    density.density
}

private fun formatClock(): String =
    SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
