package io.github.fanqieyuedu.reader.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.fanqieyuedu.reader.ui.reader.engine.ReaderSettings
import io.github.fanqieyuedu.reader.ui.theme.ColorSchemeModeOptions
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Delete
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import uniffi.reader_core.ReplaceRuleItem
import uniffi.reader_core.StorageStats

@Composable
fun SettingsScreen(
    colorSchemeModeIndex: Int,
    readerSettings: ReaderSettings,
    storageStats: StorageStats?,
    replaceRules: List<ReplaceRuleItem>,
    onColorSchemeModeChange: (Int) -> Unit,
    onUpdateReaderSettings: (ReaderSettings) -> Unit,
    onPickFontFolder: () -> Unit,
    onClearTempCache: () -> Unit,
    onClearOfflineCache: () -> Unit,
    onUpsertReplaceRule: (ReplaceRuleItem) -> Unit,
    onDeleteReplaceRule: (String) -> Unit,
) {
    var showColorSheet by remember { mutableStateOf(false) }
    var showRulesSheet by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }

    var ruleName by remember { mutableStateOf("") }
    var rulePattern by remember { mutableStateOf("") }
    var ruleReplacement by remember { mutableStateOf("") }
    var ruleIsRegex by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        Text(
            text = "设置",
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
                    ArrowPreference(
                        title = "外观配色",
                        summary = ColorSchemeModeOptions.getOrElse(colorSchemeModeIndex) { "跟随系统" },
                        onClick = { showColorSheet = true },
                    )
                    SwitchPreference(
                        title = "墨水屏模式",
                        summary = "全局禁用动画与水波纹，强制纯白纯黑瞬切",
                        checked = readerSettings.eInkMode,
                        onCheckedChange = { onUpdateReaderSettings(readerSettings.copy(eInkMode = it)) },
                    )
                }
            }

            item {
                Card(colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer)) {
                    ArrowPreference(
                        title = "导入外置字体目录",
                        summary = "授权包含 .ttf / .otf 字体的目录供阅读器调用",
                        onClick = onPickFontFolder,
                    )
                    SwitchPreference(
                        title = "音量键翻页",
                        checked = readerSettings.volumeKeyPaging,
                        onCheckedChange = { onUpdateReaderSettings(readerSettings.copy(volumeKeyPaging = it)) },
                    )
                    ArrowPreference(
                        title = "净化替换规则",
                        summary = "已配置 ${replaceRules.size} 条（兼容 Legado ReplaceRule）",
                        onClick = { showRulesSheet = true },
                    )
                }
            }

            item {
                Card(colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer)) {
                    ArrowPreference(
                        title = "清除临时浏览缓存",
                        summary = storageStats?.let {
                            "${it.tempCacheEntries} 章 · ${formatBytes(it.tempCacheBytes.toLong())}（不影响书架、进度与离线正文）"
                        } ?: "统计中...",
                        onClick = onClearTempCache,
                    )
                    ArrowPreference(
                        title = "删除离线正文缓存",
                        summary = storageStats?.let {
                            "${it.offlineCacheEntries} 章 · ${formatBytes(it.offlineCacheBytes.toLong())}（保留书架与进度）"
                        } ?: "统计中...",
                        onClick = onClearOfflineCache,
                    )
                }
            }

            item {
                Card(colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer)) {
                    ArrowPreference(
                        title = "关于番茄悦读",
                        summary = "v0.1.0 · Kotlin Compose + Miuix / Rust UniFFI",
                        onClick = { showAboutDialog = true },
                    )
                }
            }
        }
    }

    OverlayBottomSheet(
        show = showColorSheet,
        title = "选择外观配色",
        onDismissRequest = { showColorSheet = false },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ColorSchemeModeOptions.forEachIndexed { idx, label ->
                TextButton(
                    text = label,
                    onClick = {
                        onColorSchemeModeChange(idx)
                        showColorSheet = false
                    },
                    colors = if (colorSchemeModeIndex == idx) ButtonDefaults.textButtonColorsPrimary() else ButtonDefaults.textButtonColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    OverlayBottomSheet(
        show = showRulesSheet,
        title = "净化替换规则",
        onDismissRequest = { showRulesSheet = false },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(440.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TextField(
                value = ruleName,
                onValueChange = { ruleName = it },
                label = "规则名称",
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            TextField(
                value = rulePattern,
                onValueChange = { rulePattern = it },
                label = "匹配内容（或正则）",
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            TextField(
                value = ruleReplacement,
                onValueChange = { ruleReplacement = it },
                label = "替换为（留空即删除）",
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TextButton(
                    text = if (ruleIsRegex) "正则：开" else "正则：关",
                    onClick = { ruleIsRegex = !ruleIsRegex },
                )
                TextButton(
                    text = "添加规则",
                    onClick = {
                        if (rulePattern.isNotBlank()) {
                            onUpsertReplaceRule(
                                ReplaceRuleItem(
                                    id = "",
                                    name = ruleName.ifBlank { rulePattern.take(12) },
                                    pattern = rulePattern,
                                    replacement = ruleReplacement,
                                    isRegex = ruleIsRegex,
                                    enabled = true,
                                    bookId = null,
                                ),
                            )
                            ruleName = ""
                            rulePattern = ""
                            ruleReplacement = ""
                        }
                    },
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    modifier = Modifier.weight(1f),
                )
            }

            LazyColumn(modifier = Modifier.weight(1f)) {
                items(replaceRules, key = { it.id }) { rule ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = rule.name, fontWeight = FontWeight.Medium)
                            Text(
                                text = "${rule.pattern} → ${rule.replacement.ifEmpty { "(删除)" }}",
                                fontSize = 11.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                        IconButton(onClick = { onDeleteReplaceRule(rule.id) }) {
                            Icon(MiuixIcons.Delete, contentDescription = "删除规则")
                        }
                    }
                }
            }
        }
    }

    OverlayDialog(
        show = showAboutDialog,
        title = "关于番茄悦读",
        summary = "前后端合并单 APK 架构：\n• 前端：Kotlin + Jetpack Compose + Miuix 0.9.4（HyperOS 视觉规范）\n• 渲染：参考 shuchao 的原生 StaticLayout + Canvas 极速分页引擎\n• 交互：参考 yuyue 的本地优先、低打扰悬浮听书胶囊\n• 后端：进程内 Rust 核心（UniFFI 零回环绑定 + SQLite WAL + TXT/EPUB 流式解析 + 精确 UTF-16 TTS 分句）\n\n第二轮将接入：番茄兼容 HTTP 网关、Legado JSON 书源（含轻量纯 Rust JS 沙箱）、以及兼容 novel-sound v1.0 的 ZIP WASM 插件宿主。",
        onDismissRequest = { showAboutDialog = false },
    ) {
        TextButton(
            text = "知道了",
            onClick = { showAboutDialog = false },
            colors = ButtonDefaults.textButtonColorsPrimary(),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> String.format("%.1f KB", bytes / 1024.0)
    else -> String.format("%.2f MB", bytes / (1024.0 * 1024.0))
}
