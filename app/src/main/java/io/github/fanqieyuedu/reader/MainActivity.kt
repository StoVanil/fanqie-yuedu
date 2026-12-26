package io.github.fanqieyuedu.reader

import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import io.github.fanqieyuedu.reader.ui.audio.AudioEngineMode
import io.github.fanqieyuedu.reader.ui.audio.AudioPlayerScreen
import io.github.fanqieyuedu.reader.ui.audio.ListenHubScreen
import io.github.fanqieyuedu.reader.ui.audio.NowPlayingCapsule
import io.github.fanqieyuedu.reader.ui.discover.DiscoverScreen
import io.github.fanqieyuedu.reader.ui.reader.ReaderScreen
import io.github.fanqieyuedu.reader.ui.reader.engine.FontManager
import io.github.fanqieyuedu.reader.ui.reader.engine.ReaderSettings
import io.github.fanqieyuedu.reader.ui.settings.SettingsScreen
import io.github.fanqieyuedu.reader.ui.shelf.ShelfScreen
import io.github.fanqieyuedu.reader.ui.theme.FanqieYueduTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.NavigationBar
import top.yukonga.miuix.kmp.basic.NavigationBarItem
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Music
import top.yukonga.miuix.kmp.icon.extended.Playlist
import top.yukonga.miuix.kmp.icon.extended.Search
import top.yukonga.miuix.kmp.icon.extended.Settings
import uniffi.reader_core.BookSummary
import uniffi.reader_core.ProviderConfigInfo
import uniffi.reader_core.ReplaceRuleItem
import uniffi.reader_core.ShelfInfo
import uniffi.reader_core.StorageStats

class MainActivity : ComponentActivity() {
    private val volumeTrigger = mutableIntStateOf(0)
    private val volumeDirection = mutableIntStateOf(1)
    private var readerOpen = false
    private var volumePagingEnabled = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        val app = application as MoYueApp
        setContent {
            FanqieYueduRoot(
                app = app,
                volumeTrigger = volumeTrigger.intValue,
                volumeDirection = volumeDirection.intValue,
                onReaderVisibilityChanged = { visible -> readerOpen = visible },
                onVolumePagingSettingChanged = { enabled -> volumePagingEnabled = enabled },
            )
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (readerOpen && volumePagingEnabled) {
            if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
                volumeDirection.intValue = 1
                volumeTrigger.intValue++
                return true
            }
            if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
                volumeDirection.intValue = -1
                volumeTrigger.intValue++
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }
}

@Composable
private fun FanqieYueduRoot(
    app: MoYueApp,
    volumeTrigger: Int,
    volumeDirection: Int,
    onReaderVisibilityChanged: (Boolean) -> Unit,
    onVolumePagingSettingChanged: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repo = app.repo
    val audioCoordinator = app.audioCoordinator
    val audioState by audioCoordinator.state.collectAsState()

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var colorSchemeModeIndex by rememberSaveable { mutableIntStateOf(0) }
    var readerSettings by remember { mutableStateOf(ReaderSettings()) }
    var isGridView by rememberSaveable { mutableStateOf(true) }

    var shelves by remember { mutableStateOf<List<ShelfInfo>>(emptyList()) }
    var selectedShelfId by rememberSaveable { mutableStateOf("sys_all") }
    var books by remember { mutableStateOf<List<BookSummary>>(emptyList()) }
    var allBooks by remember { mutableStateOf<List<BookSummary>>(emptyList()) }
    var searchQuery by remember { mutableStateOf("") }
    var providers by remember { mutableStateOf<List<ProviderConfigInfo>>(emptyList()) }
    var replaceRules by remember { mutableStateOf<List<ReplaceRuleItem>>(emptyList()) }
    var storageStats by remember { mutableStateOf<StorageStats?>(null) }

    var activeReaderBook by remember { mutableStateOf<BookSummary?>(null) }
    var showAudioPlayer by remember { mutableStateOf(false) }

    fun refreshAll() {
        scope.launch {
            runCatching {
                shelves = repo.listShelves()
                books = repo.listBooks(selectedShelfId, searchQuery.ifBlank { null })
                allBooks = repo.listBooks("sys_all", null)
                providers = repo.listProviderConfigs()
                replaceRules = repo.listReplaceRules()
                storageStats = repo.getStorageStats()
            }.onFailure { err ->
                Toast.makeText(context, "加载失败：${err.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    LaunchedEffect(Unit) { refreshAll() }
    LaunchedEffect(selectedShelfId, searchQuery) {
        runCatching {
            books = repo.listBooks(selectedShelfId, searchQuery.ifBlank { null })
        }
    }
    LaunchedEffect(activeReaderBook) {
        onReaderVisibilityChanged(activeReaderBook != null && !showAudioPlayer)
    }
    LaunchedEffect(readerSettings.volumeKeyPaging) {
        onVolumePagingSettingChanged(readerSettings.volumeKeyPaging)
    }

    val importDocsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                var okCount = 0
                uris.forEach { uri ->
                    runCatching { repo.importDocumentUri(uri) }
                        .onSuccess { okCount++ }
                        .onFailure { Toast.makeText(context, "导入失败：${it.message}", Toast.LENGTH_SHORT).show() }
                }
                if (okCount > 0) {
                    Toast.makeText(context, "成功导入 $okCount 本书", Toast.LENGTH_SHORT).show()
                    refreshAll()
                }
            }
        }
    }

    val importAudioLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            val name = repo.resolveDisplayName(uri) ?: "本地音频"
            audioCoordinator.playLocalAudioUri(uri, name)
            showAudioPlayer = true
        }
    }

    val pickFontFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { treeUri ->
        if (treeUri != null) {
            scope.launch {
                val imported = withContext(Dispatchers.IO) {
                    FontManager.importFontsFromTreeUri(context, treeUri)
                }
                Toast.makeText(context, "已导入 ${imported.size} 个字体文件", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val readerDarkOverride = activeReaderBook?.let { !readerSettings.effectiveTheme().isDark }

    FanqieYueduTheme(
        colorSchemeModeIndex = colorSchemeModeIndex,
        eInkMode = readerSettings.eInkMode,
        overrideDarkStatusBarIcons = if (showAudioPlayer) null else readerDarkOverride,
    ) {
        Scaffold { _ ->
            Box(modifier = Modifier.fillMaxSize()) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                    ) {
                        when (selectedTab) {
                            0 -> ShelfScreen(
                                shelves = shelves,
                                selectedShelfId = selectedShelfId,
                                books = books,
                                searchQuery = searchQuery,
                                isGridView = isGridView,
                                onSelectShelf = { selectedShelfId = it },
                                onSearchQueryChange = { searchQuery = it },
                                onToggleGridView = { isGridView = !isGridView },
                                onCreateShelf = { name ->
                                    scope.launch {
                                        runCatching { repo.createShelf(name) }
                                            .onSuccess { refreshAll() }
                                            .onFailure { Toast.makeText(context, it.message, Toast.LENGTH_SHORT).show() }
                                    }
                                },
                                onImportLocal = {
                                    importDocsLauncher.launch(arrayOf("text/plain", "application/epub+zip", "*/*"))
                                },
                                onSeedDemo = {
                                    scope.launch {
                                        runCatching { repo.seedDemoBook() }
                                            .onSuccess {
                                                Toast.makeText(context, "已添加示例书", Toast.LENGTH_SHORT).show()
                                                refreshAll()
                                            }
                                            .onFailure { Toast.makeText(context, it.message, Toast.LENGTH_SHORT).show() }
                                    }
                                },
                                onOpenBook = { book ->
                                    scope.launch {
                                        val latest = runCatching { repo.getBook(book.id) }.getOrDefault(book)
                                        activeReaderBook = latest
                                    }
                                },
                                onListenBook = { book ->
                                    audioCoordinator.startTtsFromBook(book, book.audioChapterIndex.toInt(), 0)
                                    showAudioPlayer = true
                                },
                                onTogglePin = { book ->
                                    scope.launch {
                                        runCatching { repo.setBookPinned(book.id, !book.pinned) }
                                        refreshAll()
                                    }
                                },
                                onAssignShelves = { book, shelfIds ->
                                    scope.launch {
                                        runCatching { repo.setBookShelves(book.id, shelfIds) }
                                        refreshAll()
                                    }
                                },
                                onDeleteBook = { book ->
                                    scope.launch {
                                        runCatching { repo.deleteBook(book.id) }
                                        Toast.makeText(context, "已删除《${book.title}》", Toast.LENGTH_SHORT).show()
                                        refreshAll()
                                    }
                                },
                            )

                            1 -> DiscoverScreen(
                                providers = providers,
                                onSaveEndpoint = { id, url, enabled ->
                                    scope.launch {
                                        runCatching { repo.updateProviderEndpoint(id, url, enabled) }
                                            .onSuccess {
                                                Toast.makeText(context, "已保存书源端点配置", Toast.LENGTH_SHORT).show()
                                                refreshAll()
                                            }
                                    }
                                },
                            )

                            2 -> ListenHubScreen(
                                books = allBooks,
                                audioState = audioState,
                                onListenBook = { book ->
                                    audioCoordinator.startTtsFromBook(book, book.audioChapterIndex.toInt(), 0)
                                    showAudioPlayer = true
                                },
                                onPickAudioFile = { importAudioLauncher.launch(arrayOf("audio/*")) },
                                onOpenAudioPlayer = { showAudioPlayer = true },
                            )

                            3 -> SettingsScreen(
                                colorSchemeModeIndex = colorSchemeModeIndex,
                                readerSettings = readerSettings,
                                storageStats = storageStats,
                                replaceRules = replaceRules,
                                onColorSchemeModeChange = { colorSchemeModeIndex = it },
                                onUpdateReaderSettings = { readerSettings = it },
                                onPickFontFolder = { pickFontFolderLauncher.launch(null) },
                                onClearTempCache = {
                                    scope.launch {
                                        val n = runCatching { repo.clearTempCache() }.getOrDefault(0)
                                        Toast.makeText(context, "已清除 $n 章临时缓存", Toast.LENGTH_SHORT).show()
                                        refreshAll()
                                    }
                                },
                                onClearOfflineCache = {
                                    scope.launch {
                                        val n = runCatching { repo.clearOfflineCache(null) }.getOrDefault(0)
                                        Toast.makeText(context, "已清除 $n 章离线缓存", Toast.LENGTH_SHORT).show()
                                        refreshAll()
                                    }
                                },
                                onUpsertReplaceRule = { rule ->
                                    scope.launch {
                                        runCatching { repo.upsertReplaceRule(rule) }
                                            .onSuccess { refreshAll() }
                                            .onFailure { Toast.makeText(context, "规则无效：${it.message}", Toast.LENGTH_SHORT).show() }
                                    }
                                },
                                onDeleteReplaceRule = { id ->
                                    scope.launch {
                                        runCatching { repo.deleteReplaceRule(id) }
                                        refreshAll()
                                    }
                                },
                            )
                        }
                    }

                    // Persistent floating listening capsule above bottom bar (inspired by yuyue)
                    NowPlayingCapsule(
                        audioState = audioState,
                        onExpand = { showAudioPlayer = true },
                        onPlayPause = { audioCoordinator.togglePlayPause() },
                        onNext = {
                            if (audioState.mode == AudioEngineMode.SYSTEM_TTS) {
                                audioCoordinator.skipSentence(1)
                            } else {
                                audioCoordinator.seekMediaTo(audioState.mediaPositionMs + 15_000L)
                            }
                        },
                    )

                    NavigationBar {
                        NavigationBarItem(
                            selected = selectedTab == 0,
                            onClick = { selectedTab = 0 },
                            icon = MiuixIcons.Playlist,
                            label = "书架",
                        )
                        NavigationBarItem(
                            selected = selectedTab == 1,
                            onClick = { selectedTab = 1 },
                            icon = MiuixIcons.Search,
                            label = "发现",
                        )
                        NavigationBarItem(
                            selected = selectedTab == 2,
                            onClick = { selectedTab = 2 },
                            icon = MiuixIcons.Music,
                            label = "听书",
                        )
                        NavigationBarItem(
                            selected = selectedTab == 3,
                            onClick = { selectedTab = 3 },
                            icon = MiuixIcons.Settings,
                            label = "我的",
                        )
                    }
                }

                // Fullscreen native StaticLayout reader overlay
                activeReaderBook?.let { book ->
                    ReaderScreen(
                        book = book,
                        repo = repo,
                        settings = readerSettings,
                        audioCoordinator = audioCoordinator,
                        volumeKeyTrigger = volumeTrigger,
                        volumeKeyDirection = volumeDirection,
                        onUpdateSettings = { readerSettings = it },
                        onOpenAudioPlayer = { showAudioPlayer = true },
                        onPickFontFolder = { pickFontFolderLauncher.launch(null) },
                        onClose = {
                            activeReaderBook = null
                            refreshAll()
                        },
                    )
                }

                // Fullscreen immersive listening screen
                if (showAudioPlayer) {
                    AudioPlayerScreen(
                        state = audioState,
                        coordinator = audioCoordinator,
                        onBackToReader = audioState.bookId?.let { bid ->
                            {
                                scope.launch {
                                    val target = runCatching { repo.getBook(bid) }.getOrNull()
                                    if (target != null) {
                                        activeReaderBook = target
                                        showAudioPlayer = false
                                    }
                                }
                            }
                        },
                        onDismiss = { showAudioPlayer = false },
                    )
                }
            }
        }
    }
}
