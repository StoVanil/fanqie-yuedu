# 番茄悦读（FanqieYuedu）

专注阅读与听书的高性能 Android 单体应用（**Kotlin + Jetpack Compose + Miuix 前端**，**进程内 Rust Core + UniFFI 后端**）。

## 架构概览

- **UI 组件**：[compose-miuix-ui/miuix](https://github.com/compose-miuix-ui/miuix) (`0.9.4`)
- **界面参考**：[inokoru/yuyue](https://github.com/inokoru/yuyue)（低打扰、悬浮听书胶囊、同架/分书架）
- **排版渲染**：参考 [zhenlonghe/shuchao](https://github.com/zhenlonghe/shuchao)（Android 原生 `StaticLayout` + Canvas 直接绘制、无 WebView、支持墨水屏零动画瞬切）
- **后端核心**：`rust/reader-core`（UniFFI 零回环绑定、`rusqlite` WAL、TXT 编码侦测与字节偏移分章、EPUB 流式解析、净化替换规则、精确 UTF-16 TTS 分句）
- **听书引擎**：Android System TTS（逐句高亮跟随 + 自动翻页）+ Media3 ExoPlayer (`MediaLibraryService`)

## 第一轮已交付能力

- 工程骨架（Kotlin + Miuix + Rust UniFFI 单 APK 合并）
- SQLite 统一书库（全部同架 / 在线 / 本地 / 自定义分书架多对多归类）
- 本地 TXT（UTF-8 / GB18030 自动检测）与 EPUB 流式解析及封面提取
- 内置示例书一键载入与净化替换规则管理
- 原生 `StaticLayout` 分页渲染器（目录、书签、字体导入、纸张配色、墨水屏模式、音量键翻页）
- 双引擎听书系统（悬浮胶囊、沉浸听书页、音色与语速、睡眠定时、阅读器逐句高亮联动）

## 第二轮规划

- 番茄兼容 HTTP 网关（兼容 `fanqie-mcp-server` REST 协议，可配置端点）
- Legado 3.x JSON 书源引擎（含轻量纯 Rust JS 沙箱）
- 兼容 `novel-sound` v1.0 规范的 ZIP WASM 插件宿主（`wasmi`）

## 云端构建（GitHub Actions）

每次推送至 `main` 或打 `v*` 标签都会触发 `.github/workflows/android-build.yml`：
1. 运行 Rust 单元测试（`cargo test --workspace`）
2. 交叉编译 `arm64-v8a` / `armeabi-v7a` / `x86_64` 的 `libreader_core.so` 并校验 64 位 16 KiB 页对齐
3. 生成 UniFFI Kotlin 绑定代码
4. 运行 Android 单元测试并打包 `FanqieYuedu-debug.apk` 上传至 Actions Artifacts（标签推送时自动发布 Release）
