package io.github.fanqieyuedu.reader.ui.reader

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.fanqieyuedu.reader.bridge.RustCoreRepository
import io.github.fanqieyuedu.reader.ui.audio.ActiveSpeechSpan
import io.github.fanqieyuedu.reader.ui.audio.AudioCoordinator
import io.github.fanqieyuedu.reader.ui.reader.engine.FontChoice
import io.github.fanqieyuedu.reader.ui.reader.engine.FontManager
import io.github.fanqieyuedu.reader.ui.reader.engine.PageTurnMode
import io.github.fanqieyuedu.reader.ui.reader.engine.PaperTheme
import io.github.fanqieyuedu.reader.ui.reader.engine.ReaderSettings
import io.github.fanqieyuedu.reader.ui.reader.engine.TextEngine
import io.github.fanqieyuedu.reader.ui.reader.engine.TextParams
import io.github.fanqieyuedu.reader.ui.reader.engine.TextSpot
import kotlinx.coroutines.launch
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
import top.yukonga.miuix.kmp.icon.extended.Delete
import top.yukonga.miuix.kmp.icon.extended.Favorites
import top.yukonga.miuix.kmp.icon.extended.ListView
import top.yukonga.miuix.kmp.icon.extended.Play
import top.yukonga.miuix.kmp.icon.extended.Settings
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import uniffi.reader_core.BookSummary
import uniffi.reader_core.BookmarkItem
import uniffi.reader_core.ChapterMeta

enum class ReaderPanel {
    NONE,
    TOC,
    TYPOGRAPHY,
}

@Composable
fun ReaderScreen(
    book: BookSummary,
    repo: RustCoreRepository,
    settings: ReaderSettings,
    audioCoordinator: AudioCoordinator,
    volumeKeyTrigger: Int,
    volumeKeyDirection: Int,
    onUpdateSettings: (ReaderSettings) -> Unit,
    onOpenAudioPlayer: () -> Unit,
    onPickFontFolder: () -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    var showMenu by remember { mutableStateOf(false) }
    var activePanel by remember { mutableStateOf(ReaderPanel.NONE) }
    var chapters by remember { mutableStateOf<List<ChapterMeta>>(emptyList()) }
    var bookmarks by remember { mutableStateOf<List<BookmarkItem>>(emptyList()) }
    var tocTab by remember { mutableStateOf(0) } // 0 = chapters, 1 = bookmarks
    var tocReversed by remember { mutableStateOf(false) }
    var installedFonts by remember { mutableStateOf<List<FontChoice>>(FontManager.listInstalledFonts(context)) }

    var contentSize by remember { mutableStateOf(0 to 0) }

    val engine = remember(book.id) {
        TextEngine(
            scope = scope,
            repo = repo,
            bookId = book.id,
            totalChapters = book.totalChapters.toInt().coerceAtLeast(1),
            startChapter = book.readChapterIndex.toInt(),
            startOffset = book.readCharOffset.toInt(),
            onProgressChanged = { chIdx, offset, hint ->
                scope.launch {
                    runCatching {
                        repo.saveReadingProgress(book.id, chIdx, offset, hint.toJson())
                    }
                }
            },
        )
    }

    val currentPage by engine.page.collectAsState()
    val isLoading by engine.isLoading.collectAsState()
    val errorMsg by engine.error.collectAsState()
    val activeSpeech by audioCoordinator.activeSpeech.collectAsState()

    // Volume key paging support
    LaunchedEffect(volumeKeyTrigger) {
        if (volumeKeyTrigger > 0 && !showMenu && activePanel == ReaderPanel.NONE) {
            if (!engine.turn(volumeKeyDirection > 0)) {
                Toast.makeText(
                    context,
                    if (volumeKeyDirection > 0) "已经是最后一页" else "已经是第一页",
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    // Follow active TTS sentence automatically across pages/chapters
    LaunchedEffect(activeSpeech) {
        val sp: ActiveSpeechSpan = activeSpeech ?: return@LaunchedEffect
        if (sp.bookId == book.id) {
            engine.followSpeech(sp.chapterIndex, sp.charStart)
        }
    }

    // Rebuild TextParams whenever layout dimensions or typography settings change
    LaunchedEffect(contentSize, settings, density.density, density.fontScale) {
        val (w, h) = contentSize
        if (w > 0 && h > 0) {
            val typeface = FontManager.resolveTypeface(settings.fontPath, settings.useSerif)
            val fontKey = settings.fontPath ?: if (settings.useSerif) "serif" else "sans"
            val params = TextParams.create(
                contentWidthPx = w,
                contentHeightPx = h,
                density = density.density,
                scaledDensity = density.density * density.fontScale,
                settings = settings,
                typeface = typeface,
                fontKey = fontKey,
            )
            engine.setParams(params)
        }
    }

    LaunchedEffect(book.id) {
        chapters = runCatching { repo.listChapters(book.id) }.getOrDefault(emptyList())
        bookmarks = runCatching { repo.listBookmarks(book.id) }.getOrDefault(emptyList())
    }

    BackHandler {
        when {
            activePanel != ReaderPanel.NONE -> activePanel = ReaderPanel.NONE
            showMenu -> showMenu = false
            else -> onClose()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            // Nothing extra required; progress is persisted on every turn
        }
    }

    val effectiveTheme = settings.effectiveTheme()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(effectiveTheme.backgroundColor))
            .pointerInput(book.id, showMenu) {
                detectTapGestures { offset ->
                    if (showMenu) {
                        showMenu = false
                        return@detectTapGestures
                    }
                    val xRatio = offset.x / size.width.toFloat().coerceAtLeast(1f)
                    when {
                        xRatio < 0.3f -> {
                            if (!engine.turn(false)) {
                                Toast.makeText(context, "已经是第一页", Toast.LENGTH_SHORT).show()
                            }
                        }
                        xRatio > 0.7f -> {
                            if (!engine.turn(true)) {
                                Toast.makeText(context, "已经是最后一页", Toast.LENGTH_SHORT).show()
                            }
                        }
                        else -> showMenu = true
                    }
                }
            }
            .pointerInput(book.id) {
                var totalDrag = 0f
                detectHorizontalDragGestures(
                    onDragStart = { totalDrag = 0f },
                    onHorizontalDrag = { _, dragAmount -> totalDrag += dragAmount },
                    onDragEnd = {
                        if (totalDrag < -72f) {
                            engine.turn(true)
                        } else if (totalDrag > 72f) {
                            engine.turn(false)
                        }
                    },
                )
            },
    ) {
        ReaderPageSurface(
            page = currentPage,
            bookId = book.id,
            settings = settings,
            activeSpeech = activeSpeech,
            onContentSizeChanged = { w, h -> contentSize = w to h },
        )

        if (isLoading && currentPage == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "正在排版...",
                    color = Color(effectiveTheme.secondaryTextColor),
                    fontSize = 14.sp,
                )
            }
        }

        if (errorMsg != null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = errorMsg.orEmpty(),
                        color = Color(effectiveTheme.textColor),
                        fontSize = 14.sp,
                    )
                    Spacer(Modifier.height(12.dp))
                    TextButton(
                        text = "重试",
                        onClick = { engine.invalidateCurrentAndReload() },
                    )
                }
            }
        }

        // Independent overlay menu so正文 Canvas does not recompute
        if (showMenu) {
            ReaderTopBar(
                title = book.title,
                chapterTitle = currentPage?.chapterTitle.orEmpty(),
                onBack = onClose,
                onAddBookmark = {
                    val p = currentPage ?: return@ReaderTopBar
                    scope.launch {
                        val bm = runCatching {
                            repo.addBookmark(
                                bookId = book.id,
                                chapterIndex = p.chapterIndex,
                                chapterTitle = p.chapterTitle,
                                charOffset = p.charOffset,
                                snippet = p.layout.snippetAt(p.pageIndex),
                            )
                        }.getOrNull()
                        if (bm != null) {
                            bookmarks = runCatching { repo.listBookmarks(book.id) }.getOrDefault(bookmarks)
                            Toast.makeText(context, "已添加书签", Toast.LENGTH_SHORT).show()
                        }
                    }
                },
                onListen = {
                    val p = currentPage
                    showMenu = false
                    audioCoordinator.startTtsFromBook(
                        book = book,
                        chapterIndex = p?.chapterIndex ?: book.readChapterIndex.toInt(),
                        charOffset = p?.charOffset ?: 0,
                    )
                    onOpenAudioPlayer()
                },
                modifier = Modifier.align(Alignment.TopCenter),
            )

            ReaderBottomBar(
                currentChapterIndex = currentPage?.chapterIndex ?: 0,
                totalChapters = book.totalChapters.toInt().coerceAtLeast(1),
                onPrevChapter = {
                    val cur = currentPage?.chapterIndex ?: 0
                    if (cur > 0) engine.jumpTo(cur - 1, TextSpot.Offset(0))
                },
                onNextChapter = {
                    val cur = currentPage?.chapterIndex ?: 0
                    if (cur + 1 < book.totalChapters.toInt()) engine.jumpTo(cur + 1, TextSpot.Offset(0))
                },
                onSeekChapter = { idx ->
                    engine.jumpTo(idx, TextSpot.Offset(0))
                },
                onOpenToc = {
                    showMenu = false
                    activePanel = ReaderPanel.TOC
                },
                onOpenTypography = {
                    installedFonts = FontManager.listInstalledFonts(context)
                    showMenu = false
                    activePanel = ReaderPanel.TYPOGRAPHY
                },
                onToggleDark = {
                    val nextTheme = if (settings.paperTheme.isDark) PaperTheme.WARM_PARCHMENT else PaperTheme.NIGHT_GRAY
                    onUpdateSettings(settings.copy(paperTheme = nextTheme, eInkMode = false))
                },
                isDark = effectiveTheme.isDark,
                onStartListen = {
                    val p = currentPage
                    showMenu = false
                    audioCoordinator.startTtsFromBook(
                        book = book,
                        chapterIndex = p?.chapterIndex ?: book.readChapterIndex.toInt(),
                        charOffset = p?.charOffset ?: 0,
                    )
                    onOpenAudioPlayer()
                },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }

        // TOC & Bookmarks bottom sheet
        OverlayBottomSheet(
            show = activePanel == ReaderPanel.TOC,
            title = if (tocTab == 0) "目录（${chapters.size}）" else "书签（${bookmarks.size}）",
            onDismissRequest = { activePanel = ReaderPanel.NONE },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(440.dp)
                    .padding(bottom = 16.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        text = "章节目录",
                        onClick = { tocTab = 0 },
                        colors = if (tocTab == 0) ButtonDefaults.textButtonColorsPrimary() else ButtonDefaults.textButtonColors(),
                    )
                    TextButton(
                        text = "我的书签",
                        onClick = {
                            tocTab = 1
                            scope.launch {
                                bookmarks = runCatching { repo.listBookmarks(book.id) }.getOrDefault(emptyList())
                            }
                        },
                        colors = if (tocTab == 1) ButtonDefaults.textButtonColorsPrimary() else ButtonDefaults.textButtonColors(),
                    )
                    Spacer(Modifier.weight(1f))
                    if (tocTab == 0) {
                        TextButton(
                            text = if (tocReversed) "正序" else "倒序",
                            onClick = { tocReversed = !tocReversed },
                        )
                    }
                }

                if (tocTab == 0) {
                    val shown = if (tocReversed) chapters.reversed() else chapters
                    val curCh = currentPage?.chapterIndex ?: -1
                    LazyColumn(modifier = Modifier.weight(1f)) {
                        items(shown, key = { it.index.toInt() }) { ch ->
                            val selected = ch.index.toInt() == curCh
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) MiuixTheme.colorScheme.primary.copy(alpha = 0.12f) else Color.Transparent)
                                    .clickable {
                                        engine.jumpTo(ch.index.toInt(), TextSpot.Offset(0))
                                        activePanel = ReaderPanel.NONE
                                    }
                                    .padding(horizontal = 12.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = ch.title,
                                    color = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                } else {
                    if (bookmarks.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                text = "暂无书签，点击阅读菜单右上角书签按钮添加",
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                    } else {
                        LazyColumn(modifier = Modifier.weight(1f)) {
                            items(bookmarks, key = { it.id }) { bm ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            engine.jumpTo(bm.chapterIndex.toInt(), TextSpot.Offset(bm.charOffset.toInt()))
                                            activePanel = ReaderPanel.NONE
                                        }
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = bm.chapterTitle,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = bm.snippet,
                                            fontSize = 12.sp,
                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            scope.launch {
                                                runCatching { repo.deleteBookmark(bm.id) }
                                                bookmarks = runCatching { repo.listBookmarks(book.id) }.getOrDefault(emptyList())
                                            }
                                        },
                                    ) {
                                        Icon(MiuixIcons.Delete, contentDescription = "删除书签")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Typography & Theme panel
        OverlayBottomSheet(
            show = activePanel == ReaderPanel.TYPOGRAPHY,
            title = "排版与主题",
            onDismissRequest = { activePanel = ReaderPanel.NONE },
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(460.dp)
                    .padding(bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    Card(colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer)) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(text = "纸张配色", fontWeight = FontWeight.Medium)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                PaperTheme.entries.take(5).forEach { pt ->
                                    val selected = !settings.eInkMode && settings.paperTheme == pt
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(40.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(Color(pt.backgroundColor))
                                            .clickable {
                                                onUpdateSettings(settings.copy(paperTheme = pt, eInkMode = false))
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = if (selected) "✓${pt.label.take(1)}" else pt.label.take(2),
                                            color = Color(pt.textColor),
                                            fontSize = 11.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    Card(colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer)) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            LabeledSliderRow(
                                label = "字号",
                                valueText = "${settings.fontSizeSp.toInt()} sp",
                                value = settings.fontSizeSp,
                                valueRange = 13f..32f,
                                onValueChange = { onUpdateSettings(settings.copy(fontSizeSp = it)) },
                            )
                            LabeledSliderRow(
                                label = "行距",
                                valueText = String.format("%.2fx", settings.lineSpacingMultiplier),
                                value = settings.lineSpacingMultiplier,
                                valueRange = 1.2f..2.2f,
                                onValueChange = { onUpdateSettings(settings.copy(lineSpacingMultiplier = it)) },
                            )
                            LabeledSliderRow(
                                label = "左右边距",
                                valueText = "${settings.horizontalPaddingDp.toInt()} dp",
                                value = settings.horizontalPaddingDp,
                                valueRange = 8f..40f,
                                onValueChange = { onUpdateSettings(settings.copy(horizontalPaddingDp = it)) },
                            )
                        }
                    }
                }

                item {
                    Card(colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer)) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(text = "字体", fontWeight = FontWeight.Medium)
                                TextButton(
                                    text = "导入字体目录",
                                    onClick = onPickFontFolder,
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                installedFonts.take(4).forEach { font ->
                                    val selected = font.path == settings.fontPath && font.useSerif == settings.useSerif
                                    TextButton(
                                        text = font.label,
                                        onClick = {
                                            onUpdateSettings(settings.copy(fontPath = font.path, useSerif = font.useSerif))
                                        },
                                        colors = if (selected) ButtonDefaults.textButtonColorsPrimary() else ButtonDefaults.textButtonColors(),
                                    )
                                }
                            }
                        }
                    }
                }

                item {
                    Card(colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer)) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(text = "翻页方式", fontWeight = FontWeight.Medium)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PageTurnMode.entries.forEach { mode ->
                                    val selected = settings.effectiveTurnMode() == mode
                                    TextButton(
                                        text = mode.label,
                                        onClick = { onUpdateSettings(settings.copy(pageTurnMode = mode)) },
                                        colors = if (selected) ButtonDefaults.textButtonColorsPrimary() else ButtonDefaults.textButtonColors(),
                                    )
                                }
                            }
                        }
                    }
                }

                item {
                    Card(colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer)) {
                        SwitchPreference(
                            title = "墨水屏模式（零动画 / 高对比）",
                            summary = "禁用过渡动画、水波纹并强制纯白纯黑瞬切",
                            checked = settings.eInkMode,
                            onCheckedChange = { onUpdateSettings(settings.copy(eInkMode = it)) },
                        )
                        SwitchPreference(
                            title = "首行缩进两字符",
                            checked = settings.indentFirstLine,
                            onCheckedChange = { onUpdateSettings(settings.copy(indentFirstLine = it)) },
                        )
                        SwitchPreference(
                            title = "字体加粗（防发虚）",
                            checked = settings.fakeBold,
                            onCheckedChange = { onUpdateSettings(settings.copy(fakeBold = it)) },
                        )
                        SwitchPreference(
                            title = "音量键翻页",
                            checked = settings.volumeKeyPaging,
                            onCheckedChange = { onUpdateSettings(settings.copy(volumeKeyPaging = it)) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LabeledSliderRow(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(text = label, fontSize = 13.sp)
            Text(text = valueText, fontSize = 13.sp, color = MiuixTheme.colorScheme.primary)
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun ReaderTopBar(
    title: String,
    chapterTitle: String,
    onBack: () -> Unit,
    onAddBookmark: () -> Unit,
    onListen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(MiuixTheme.colorScheme.surface.copy(alpha = 0.96f))
            .statusBarsPadding()
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(MiuixIcons.Back, contentDescription = "返回书架")
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (chapterTitle.isNotBlank()) {
                Text(
                    text = chapterTitle,
                    fontSize = 11.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        IconButton(onClick = onAddBookmark) {
            Icon(MiuixIcons.Favorites, contentDescription = "添加书签")
        }
        IconButton(onClick = onListen) {
            Icon(MiuixIcons.Play, contentDescription = "听书")
        }
    }
}

@Composable
private fun ReaderBottomBar(
    currentChapterIndex: Int,
    totalChapters: Int,
    isDark: Boolean,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onSeekChapter: (Int) -> Unit,
    onOpenToc: () -> Unit,
    onOpenTypography: () -> Unit,
    onToggleDark: () -> Unit,
    onStartListen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var sliderVal by remember(currentChapterIndex) { mutableFloatStateOf(currentChapterIndex.toFloat()) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MiuixTheme.colorScheme.surface.copy(alpha = 0.96f))
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(text = "上一章", onClick = onPrevChapter)
            Slider(
                value = sliderVal,
                onValueChange = { sliderVal = it },
                onValueChangeFinished = { onSeekChapter(sliderVal.toInt()) },
                valueRange = 0f..(totalChapters - 1).coerceAtLeast(1).toFloat(),
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 6.dp),
            )
            TextButton(text = "下一章", onClick = onNextChapter)
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceAround,
        ) {
            BottomMenuAction(icon = MiuixIcons.ListView, label = "目录", onClick = onOpenToc)
            BottomMenuAction(icon = MiuixIcons.Play, label = "朗读", onClick = onStartListen)
            BottomMenuAction(icon = MiuixIcons.Settings, label = "排版", onClick = onOpenTypography)
            TextButton(
                text = if (isDark) "日间" else "夜间",
                onClick = onToggleDark,
            )
        }
    }
}

@Composable
private fun BottomMenuAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = label, modifier = Modifier.size(20.dp))
        Spacer(Modifier.height(2.dp))
        Text(text = label, fontSize = 11.sp)
    }
}
