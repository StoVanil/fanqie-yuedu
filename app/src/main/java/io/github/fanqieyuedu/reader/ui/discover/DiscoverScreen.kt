package io.github.fanqieyuedu.reader.ui.discover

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import uniffi.reader_core.ProviderConfigInfo

@Composable
fun DiscoverScreen(
    providers: List<ProviderConfigInfo>,
    onSaveEndpoint: (providerId: String, endpoint: String, enabled: Boolean) -> Unit,
) {
    var editingProvider by remember { mutableStateOf<ProviderConfigInfo?>(null) }
    var endpointDraft by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        Text(
            text = "发现与书源",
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
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(text = "当前阶段：第一轮核心闭环", fontWeight = FontWeight.SemiBold)
                        Text(
                            text = "本地 TXT / EPUB 流式解析、StaticLayout 极速排版渲染器与双引擎听书已就绪。三大在线书源引擎的 Rust 接口与配置持久化已预留，将在第二轮接入。",
                            fontSize = 13.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
            }

            items(providers, key = { it.providerId }) { p ->
                Card(colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer)) {
                    ArrowPreference(
                        title = p.displayName,
                        summary = buildString {
                            append(p.statusLabel)
                            if (p.endpointUrl.isNotBlank()) {
                                append("\n端点：")
                                append(p.endpointUrl)
                            }
                        },
                        onClick = {
                            editingProvider = p
                            endpointDraft = p.endpointUrl
                        },
                    )
                }
            }
        }
    }

    OverlayDialog(
        show = editingProvider != null,
        title = editingProvider?.displayName.orEmpty(),
        onDismissRequest = { editingProvider = null },
    ) {
        val target = editingProvider
        if (target != null) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = if (target.providerId == "fanqie_http") {
                        "预配置 fanqie-mcp-server 兼容 HTTP 网关地址，第二轮上线后将直接复用此配置。"
                    } else {
                        "可选预设订阅地址或备注，将在第二轮接入完整引擎。"
                    },
                    fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                TextField(
                    value = endpointDraft,
                    onValueChange = { endpointDraft = it },
                    label = "端点 URL",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TextButton(
                        text = "取消",
                        onClick = { editingProvider = null },
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        text = "保存",
                        onClick = {
                            onSaveEndpoint(target.providerId, endpointDraft, true)
                            editingProvider = null
                        },
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}
