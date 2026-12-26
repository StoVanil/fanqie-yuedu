package io.github.fanqieyuedu.reader.ui.shelf

import android.graphics.BitmapFactory
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Add
import top.yukonga.miuix.kmp.icon.extended.GridView
import top.yukonga.miuix.kmp.icon.extended.ListView
import top.yukonga.miuix.kmp.icon.extended.Search
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.squircle.squircleClip
import top.yukonga.miuix.kmp.theme.MiuixTheme
import uniffi.reader_core.BookSummary
import uniffi.reader_core.OriginType
import uniffi.reader_core.ShelfInfo
import java.io.File

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ShelfScreen(
    shelves: List<ShelfInfo>,
    selectedShelfId: String,
    books: List<BookSummary>,
    searchQuery: String,
    isGridView: Boolean,
    onSelectShelf: (String) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onToggleGridView: () -> Unit,
    onCreateShelf: (String) -> Unit,
    onImportLocal: () -> Unit,
    onSeedDemo: () -> Unit,
    onOpenBook: (BookSummary) -> Unit,
    onListenBook: (BookSummary) -> Unit,
    onTogglePin: (BookSummary) -> Unit,
    onAssignShelves: (BookSummary, List<String>) -> Unit,
    onDeleteBook: (BookSummary) -> Unit,
) {
    var showSearch by remember { mutableStateOf(false) }
    var showCreateShelfDialog by remember { mutableStateOf(false) }
    var newShelfName by remember { mutableStateOf("") }
    var actionBook by remember { mutableStateOf<BookSummary?>(null) }
    var assignShelfBook by remember { mutableStateOf<BookSummary?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        // Top header bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "番茄悦读",
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { showSearch = !showSearch }) {
                Icon(MiuixIcons.Search, contentDescription = "搜索书架")
            }
            IconButton(onClick = onToggleGridView) {
                Icon(
                    imageVector = if (isGridView) MiuixIcons.ListView else MiuixIcons.GridView,
                    contentDescription = "切换视图",
                )
            }
            IconButton(onClick = onImportLocal) {
                Icon(MiuixIcons.Add, contentDescription = "导入本地书籍")
            }
        }

        if (showSearch) {
            TextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                label = "搜索书名或作者",
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                singleLine = true,
            )
        }

        // Shelf switcher pills (Unified / Online / Local / Custom)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            shelves.forEach { shelf ->
                val selected = shelf.id == selectedShelfId
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            if (selected) MiuixTheme.colorScheme.primary
                            else MiuixTheme.colorScheme.surfaceContainerHighest,
                        )
                        .clickable { onSelectShelf(shelf.id) }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = "${shelf.name} ${shelf.bookCount}",
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (selected) MiuixTheme.colorScheme.onPrimary else MiuixTheme.colorScheme.onSurface,
                    )
                }
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(MiuixTheme.colorScheme.surfaceContainer)
                    .clickable {
                        newShelfName = ""
                        showCreateShelfDialog = true
                    }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text(text = "+ 新建书架", fontSize = 12.sp, color = MiuixTheme.colorScheme.primary)
            }
        }

        // Content area
        if (books.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(text = "书架空空如也", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = "导入本地 TXT / EPUB 电子书，或载入内置示例书立即体验极速排版与听书。",
                            fontSize = 13.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            TextButton(
                                text = "导入本地书",
                                onClick = onImportLocal,
                                colors = ButtonDefaults.textButtonColorsPrimary(),
                            )
                            TextButton(
                                text = "载入示例书",
                                onClick = onSeedDemo,
                            )
                        }
                    }
                }
            }
        } else if (isGridView) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                items(books, key = { it.id }) { book ->
                    BookGridItem(
                        book = book,
                        onClick = { onOpenBook(book) },
                        onLongClick = { actionBook = book },
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(books, key = { it.id }) { book ->
                    BookListItem(
                        book = book,
                        onClick = { onOpenBook(book) },
                        onLongClick = { actionBook = book },
                    )
                }
            }
        }
    }

    // Create custom shelf dialog
    OverlayDialog(
        show = showCreateShelfDialog,
        title = "新建分书架",
        onDismissRequest = { showCreateShelfDialog = false },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TextField(
                value = newShelfName,
                onValueChange = { newShelfName = it },
                label = "例如：夜间精读 / 经典名著",
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TextButton(
                    text = "取消",
                    onClick = { showCreateShelfDialog = false },
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    text = "创建",
                    onClick = {
                        val trimmed = newShelfName.trim()
                        if (trimmed.isNotEmpty()) {
                            onCreateShelf(trimmed)
                            showCreateShelfDialog = false
                        }
                    },
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }

    // Book action sheet
    OverlayBottomSheet(
        show = actionBook != null,
        title = actionBook?.title.orEmpty(),
        onDismissRequest = { actionBook = null },
    ) {
        val target = actionBook
        if (target != null) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 24.dp),
                colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer),
            ) {
                ArrowPreference(
                    title = "开始阅读",
                    onClick = {
                        actionBook = null
                        onOpenBook(target)
                    },
                )
                ArrowPreference(
                    title = "一键听书（TTS 朗读）",
                    onClick = {
                        actionBook = null
                        onListenBook(target)
                    },
                )
                ArrowPreference(
                    title = if (target.pinned) "取消置顶" else "置顶到书架最前",
                    onClick = {
                        actionBook = null
                        onTogglePin(target)
                    },
                )
                ArrowPreference(
                    title = "分书架归类",
                    summary = "选择要加入的自定义书架",
                    onClick = {
                        actionBook = null
                        assignShelfBook = target
                    },
                )
                ArrowPreference(
                    title = "移出书架并删除",
                    onClick = {
                        actionBook = null
                        onDeleteBook(target)
                    },
                )
            }
        }
    }

    // Assign custom shelves sheet
    OverlayBottomSheet(
        show = assignShelfBook != null,
        title = "加入自定义书架",
        onDismissRequest = { assignShelfBook = null },
    ) {
        val target = assignShelfBook
        if (target != null) {
            val customShelves = shelves.filter { !it.isSystem }
            var selectedIds by remember(target.id) { mutableStateOf(target.shelfIds.toSet()) }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (customShelves.isEmpty()) {
                    Text(
                        text = "尚未创建自定义分书架，可在书架顶部点「+ 新建书架」。",
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(12.dp),
                    )
                } else {
                    Card(colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer)) {
                        customShelves.forEach { s ->
                            val checked = selectedIds.contains(s.id)
                            SwitchPreference(
                                title = s.name,
                                checked = checked,
                                onCheckedChange = { isOn ->
                                    selectedIds = if (isOn) selectedIds + s.id else selectedIds - s.id
                                },
                            )
                        }
                    }
                    TextButton(
                        text = "保存归类",
                        onClick = {
                            onAssignShelves(target, selectedIds.toList())
                            assignShelfBook = null
                        },
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookGridItem(
    book: BookSummary,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.72f)
                .squircleClip(10.dp)
                .background(MiuixTheme.colorScheme.surfaceContainerHighest),
        ) {
            BookCoverImage(book = book, modifier = Modifier.fillMaxSize())
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color.Black.copy(alpha = 0.62f))
                    .padding(horizontal = 4.dp, vertical = 1.dp),
            ) {
                Text(text = originBadge(book.originType), color = Color.White, fontSize = 9.sp)
            }
            if (book.pinned) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(4.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(MiuixTheme.colorScheme.primary)
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                ) {
                    Text(text = "置顶", color = MiuixTheme.colorScheme.onPrimary, fontSize = 9.sp)
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = book.title,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        val total = book.totalChapters.toInt().coerceAtLeast(1)
        val progressText = "读至 ${book.readChapterIndex.toInt() + 1}/$total 章"
        Text(
            text = progressText,
            fontSize = 10.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookListItem(
    book: BookSummary,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(48.dp)
                    .height(66.dp)
                    .squircleClip(6.dp)
                    .background(MiuixTheme.colorScheme.surfaceContainerHighest),
            ) {
                BookCoverImage(book = book, modifier = Modifier.fillMaxSize())
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = book.title,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${book.author}  ·  ${originBadge(book.originType)}",
                    fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                )
                val total = book.totalChapters.toInt().coerceAtLeast(1)
                Text(
                    text = "已读 ${book.readChapterIndex.toInt() + 1} / $total 章",
                    fontSize = 11.sp,
                    color = MiuixTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun BookCoverImage(book: BookSummary, modifier: Modifier = Modifier) {
    val bmp = remember(book.coverLocalPath) {
        val p = book.coverLocalPath ?: return@remember null
        val file = File(p)
        if (file.exists()) runCatching { BitmapFactory.decodeFile(p) }.getOrNull() else null
    }
    if (bmp != null) {
        Image(
            bitmap = bmp.asImageBitmap(),
            contentDescription = book.title,
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )
    } else {
        Box(
            modifier = modifier.padding(8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = book.title,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                color = MiuixTheme.colorScheme.onSurface,
            )
        }
    }
}

private fun originBadge(origin: OriginType): String = when (origin) {
    OriginType.LOCAL_TXT -> "TXT"
    OriginType.LOCAL_EPUB -> "EPUB"
    OriginType.FANQIE -> "番茄"
    OriginType.LEGADO -> "书源"
    OriginType.ZIP_PLUGIN -> "插件"
}
