pub mod error;
pub mod local;
pub mod model;
pub mod provider;
pub mod storage;
pub mod text;

use std::path::{Path, PathBuf};
use std::sync::Mutex;

use uuid::Uuid;

use crate::error::{ReaderError, ReaderResult};
use crate::local::{epub, txt};
use crate::model::{
    join_blocks_plain_text, AudioProgress, BookSortOrder, BookSummary, BookmarkItem, ChapterBlock,
    ChapterBlockKind, ChapterDocument, ChapterMeta, MediaType, OriginType, ProviderConfigInfo,
    ReadingProgress, ReplaceRuleItem, ShelfInfo, StorageStats, TtsSentence,
};
use crate::storage::db::{Database, NewBookRecord, NewChapterRecord};
use crate::text::cleaner::{apply_rules_to_blocks, validate_rule};
use crate::text::sentence::split_blocks_to_sentences;

uniffi::setup_scaffolding!();

#[derive(uniffi::Object)]
pub struct CoreEngine {
    db: Mutex<Database>,
    covers_dir: PathBuf,
    imported_books_dir: PathBuf,
}

#[uniffi::export]
impl CoreEngine {
    #[uniffi::constructor]
    pub fn new(data_dir: String) -> ReaderResult<Self> {
        let base = PathBuf::from(&data_dir);
        let db_path = base.join("fanqie_yuedu.db");
        let covers_dir = base.join("covers");
        let imported_books_dir = base.join("imported_books");
        std::fs::create_dir_all(&covers_dir)?;
        std::fs::create_dir_all(&imported_books_dir)?;
        let db = Database::open(&db_path)?;
        Ok(Self {
            db: Mutex::new(db),
            covers_dir,
            imported_books_dir,
        })
    }

    pub fn import_local_txt(
        &self,
        file_path: String,
        title_hint: Option<String>,
        custom_regex: Option<String>,
    ) -> ReaderResult<BookSummary> {
        let path = Path::new(&file_path);
        let idx = txt::index_txt_file(path, title_hint.as_deref(), custom_regex.as_deref())?;
        let book_id = format!("bk_{}", Uuid::new_v4().simple());
        let chapters = idx
            .chapters
            .into_iter()
            .map(|c| NewChapterRecord {
                index: c.index,
                chapter_id: format!("txt_{}", c.index),
                title: c.title,
                byte_start: c.byte_start,
                byte_end: c.byte_end,
                remote_url: None,
                audio_url: None,
            })
            .collect();
        let record = NewBookRecord {
            id: book_id,
            origin_type: OriginType::LocalTxt,
            source_id: "local".into(),
            remote_book_id: None,
            local_path: Some(file_path),
            encoding: Some(idx.encoding_label),
            media_type: MediaType::Novel,
            title: idx.title,
            author: "本地 TXT".into(),
            cover_url: None,
            cover_local_path: None,
            intro: format!("文件大小 {:.1} KB，自动识别编码并完成流式分章索引。", idx.total_bytes as f64 / 1024.0),
            language: Some("zh-Hans".into()),
            chapters,
        };
        let mut db = self.db.lock().map_err(lock_err)?;
        db.insert_book(record)
    }

    pub fn import_local_epub(
        &self,
        file_path: String,
        title_hint: Option<String>,
    ) -> ReaderResult<BookSummary> {
        let path = Path::new(&file_path);
        let meta = epub::parse_epub_metadata(path)?;
        let book_id = format!("bk_{}", Uuid::new_v4().simple());
        let cover_local_path = meta.cover_bytes.and_then(|(ext, bytes)| {
            let safe_ext = if matches!(ext.as_str(), "jpg" | "jpeg" | "png" | "webp" | "gif") {
                ext
            } else {
                "jpg".into()
            };
            let dst = self.covers_dir.join(format!("{book_id}.{safe_ext}"));
            std::fs::write(&dst, bytes).ok()?;
            Some(dst.to_string_lossy().to_string())
        });
        let title = title_hint
            .filter(|s| !s.trim().is_empty())
            .unwrap_or(meta.title);
        let chapters = meta
            .chapters
            .into_iter()
            .map(|c| NewChapterRecord {
                index: c.index,
                chapter_id: c.chapter_id,
                title: c.title,
                byte_start: 0,
                byte_end: 0,
                remote_url: None,
                audio_url: None,
            })
            .collect();
        let record = NewBookRecord {
            id: book_id,
            origin_type: OriginType::LocalEpub,
            source_id: "local".into(),
            remote_book_id: None,
            local_path: Some(file_path),
            encoding: Some("UTF-8".into()),
            media_type: MediaType::Novel,
            title,
            author: if meta.author.trim().is_empty() {
                "未知作者".into()
            } else {
                meta.author
            },
            cover_url: None,
            cover_local_path,
            intro: meta.intro,
            language: meta.language,
            chapters,
        };
        let mut db = self.db.lock().map_err(lock_err)?;
        db.insert_book(record)
    }

    /// Creates a clean built-in sample book so users can test reading + TTS immediately.
    pub fn seed_demo_book(&self) -> ReaderResult<BookSummary> {
        let book_id = format!("demo_{}", Uuid::new_v4().simple());
        let sample_chapters = vec![
            (
                "第一章 开卷有益",
                vec![
                    "欢迎使用「番茄悦读」——一款专注阅读与听书的高性能 Android 客户端。",
                    "本书由进程内的 Rust 核心引擎直接写入本地 SQLite 书库，再由基于 Android 原生 StaticLayout 的极速排版引擎一帧绘出，完全不依赖沉重的 WebView。",
                    "你可以点击屏幕左右两侧轻松翻页，或点击屏幕中央唤出 Miuix 浮层菜单。在浮层中可以切换纸张配色、调整字号行距与页边距，也可以开启「墨水屏模式」体验零动画瞬切。",
                    "点击「听书」图标后，Rust 标点分句器会为每一句话计算精确的 UTF-16 字符偏移，与阅读器实现逐句高亮跟随和自动翻页。",
                ],
            ),
            (
                "第二章 同架与分书架",
                vec![
                    "书架默认采用「全部同架」视图，将你的本地 TXT、EPUB 电子书与未来的在线作品统一陈列。顶部可以一键切换到「在线书架」「本地书库」，也可以创建任意自定义分书架。",
                    "长按书架上的任意书籍卡片，即可将它置顶、归入自定义分书架、直接开启听书，或清理离线缓存。",
                    "当你导入几十兆大小的 GBK/GB18030 TXT 小说时，Rust 会自动侦测编码、建立字节偏移章节索引，按章随机读取，翻开即读几乎没有等待。",
                ],
            ),
            (
                "第三章 双引擎听书与二期规划",
                vec![
                    "听书系统内置双引擎：其一是 Android 系统 TTS 逐句朗读，支持语速与音色切换、睡眠定时以及听读联动；其二是 Media3 ExoPlayer 音频流引擎，为本地有声书与后续在线有声书提供后台播放与锁屏控制。",
                    "在「发现」与「设置」页面中，我们已经预留好了第二轮在线服务接入点：番茄兼容 HTTP 网关（fanqie-mcp-server 协议）、Legado JSON 书源（含轻量纯 Rust JS 沙箱）以及兼容 novel-sound v1.0 规范的 ZIP WASM 插件宿主。",
                    "愿每一段静谧的阅读时光，都轻盈、安静、清晰。",
                ],
            ),
        ];

        let chapters: Vec<NewChapterRecord> = sample_chapters
            .iter()
            .enumerate()
            .map(|(i, (title, _))| NewChapterRecord {
                index: i as u32,
                chapter_id: format!("demo_ch_{i}"),
                title: (*title).to_string(),
                byte_start: 0,
                byte_end: 0,
                remote_url: None,
                audio_url: None,
            })
            .collect();

        let record = NewBookRecord {
            id: book_id.clone(),
            origin_type: OriginType::LocalTxt,
            source_id: "demo".into(),
            remote_book_id: None,
            local_path: None,
            encoding: Some("UTF-8".into()),
            media_type: MediaType::Hybrid,
            title: "番茄悦读 · 使用指南（示例书）".into(),
            author: "番茄悦读".into(),
            cover_url: None,
            cover_local_path: None,
            intro: "用于快速体验原生 StaticLayout 极速渲染、墨水屏模式、同架/分书架管理与双引擎听书逐句高亮的内置示例书。".into(),
            language: Some("zh-Hans".into()),
            chapters,
        };

        let mut db = self.db.lock().map_err(lock_err)?;
        let summary = db.insert_book(record)?;
        for (i, (title, paras)) in sample_chapters.into_iter().enumerate() {
            let mut blocks = vec![ChapterBlock {
                kind: ChapterBlockKind::Heading,
                level: 1,
                text: title.to_string(),
                image_href: None,
                anchor_id: None,
            }];
            for p in paras {
                blocks.push(ChapterBlock {
                    kind: ChapterBlockKind::Paragraph,
                    level: 0,
                    text: p.to_string(),
                    image_href: None,
                    anchor_id: None,
                });
            }
            db.save_chapter_content(&book_id, i as u32, &blocks, false)?;
        }
        Ok(summary)
    }

    pub fn list_books(
        &self,
        shelf_id: Option<String>,
        query: Option<String>,
        sort_order: BookSortOrder,
    ) -> ReaderResult<Vec<BookSummary>> {
        let db = self.db.lock().map_err(lock_err)?;
        db.list_books(shelf_id.as_deref(), query.as_deref(), sort_order)
    }

    pub fn get_book(&self, book_id: String) -> ReaderResult<BookSummary> {
        let db = self.db.lock().map_err(lock_err)?;
        db.get_book(&book_id)
    }

    pub fn delete_book(&self, book_id: String) -> ReaderResult<()> {
        let db = self.db.lock().map_err(lock_err)?;
        db.delete_book(&book_id)
    }

    pub fn set_book_pinned(&self, book_id: String, pinned: bool) -> ReaderResult<()> {
        let db = self.db.lock().map_err(lock_err)?;
        db.set_book_pinned(&book_id, pinned)
    }

    pub fn list_shelves(&self) -> ReaderResult<Vec<ShelfInfo>> {
        let db = self.db.lock().map_err(lock_err)?;
        db.list_shelves()
    }

    pub fn create_shelf(&self, name: String) -> ReaderResult<ShelfInfo> {
        let db = self.db.lock().map_err(lock_err)?;
        db.create_shelf(&name)
    }

    pub fn delete_shelf(&self, shelf_id: String) -> ReaderResult<()> {
        let db = self.db.lock().map_err(lock_err)?;
        db.delete_shelf(&shelf_id)
    }

    pub fn set_book_shelves(&self, book_id: String, shelf_ids: Vec<String>) -> ReaderResult<()> {
        let mut db = self.db.lock().map_err(lock_err)?;
        db.set_book_shelves(&book_id, &shelf_ids)
    }

    pub fn list_chapters(&self, book_id: String) -> ReaderResult<Vec<ChapterMeta>> {
        let db = self.db.lock().map_err(lock_err)?;
        db.list_chapters(&book_id)
    }

    pub fn load_chapter(&self, book_id: String, chapter_index: u32) -> ReaderResult<ChapterDocument> {
        let (origin, local_path, encoding, meta, book_total, cached, rules) = {
            let db = self.db.lock().map_err(lock_err)?;
            let book = db.get_book(&book_id)?;
            let (origin, local_path, encoding) = db.get_book_local_info(&book_id)?;
            let meta = db.get_chapter_meta(&book_id, chapter_index)?;
            let cached = db.get_cached_chapter_blocks(&book_id, chapter_index)?;
            let rules = db.list_replace_rules()?;
            (origin, local_path, encoding, meta, book.total_chapters, cached, rules)
        };

        let mut blocks = if let Some(b) = cached {
            b
        } else {
            let path_str = local_path.ok_or_else(|| ReaderError::NotFound {
                message: "章节正文未缓存且无本地文件路径".into(),
            })?;
            let path = Path::new(&path_str);
            let loaded = match origin {
                OriginType::LocalTxt => txt::read_txt_chapter_blocks(
                    path,
                    encoding.as_deref().unwrap_or("UTF-8"),
                    meta.byte_start,
                    meta.byte_end,
                    &meta.title,
                )?,
                OriginType::LocalEpub => {
                    epub::read_epub_chapter_blocks(path, &meta.chapter_id, &meta.title)?
                }
                _ => {
                    return Err(ReaderError::NotFound {
                        message: "在线书源将在第二轮接入".into(),
                    })
                }
            };
            let db = self.db.lock().map_err(lock_err)?;
            let _ = db.save_chapter_content(&book_id, chapter_index, &loaded, true);
            loaded
        };

        apply_rules_to_blocks(&mut blocks, &rules, &book_id);
        let plain_text = join_blocks_plain_text(&blocks);

        Ok(ChapterDocument {
            book_id,
            chapter_index,
            title: meta.title,
            blocks,
            plain_text,
            total_chapters: book_total,
        })
    }

    pub fn get_chapter_sentences(&self, book_id: String, chapter_index: u32) -> ReaderResult<Vec<TtsSentence>> {
        let doc = self.load_chapter(book_id, chapter_index)?;
        Ok(split_blocks_to_sentences(&doc.blocks))
    }

    pub fn read_epub_resource(&self, book_id: String, href: String) -> ReaderResult<Vec<u8>> {
        let (origin, local_path) = {
            let db = self.db.lock().map_err(lock_err)?;
            let (origin, local_path, _) = db.get_book_local_info(&book_id)?;
            (origin, local_path)
        };
        if origin != OriginType::LocalEpub {
            return Err(ReaderError::InvalidInput {
                message: "仅 EPUB 书籍支持内嵌资源读取".into(),
            });
        }
        let path_str = local_path.ok_or_else(|| ReaderError::NotFound {
            message: "未找到 EPUB 文件路径".into(),
        })?;
        epub::read_epub_resource_bytes(Path::new(&path_str), &href)
    }

    pub fn save_reading_progress(&self, progress: ReadingProgress) -> ReaderResult<()> {
        let db = self.db.lock().map_err(lock_err)?;
        db.save_reading_progress(&progress)
    }

    pub fn save_audio_progress(&self, progress: AudioProgress) -> ReaderResult<()> {
        let db = self.db.lock().map_err(lock_err)?;
        db.save_audio_progress(&progress)
    }

    pub fn add_bookmark(
        &self,
        book_id: String,
        chapter_index: u32,
        chapter_title: String,
        char_offset: u32,
        snippet: String,
        note: Option<String>,
    ) -> ReaderResult<BookmarkItem> {
        let db = self.db.lock().map_err(lock_err)?;
        db.add_bookmark(&book_id, chapter_index, &chapter_title, char_offset, &snippet, note.as_deref())
    }

    pub fn list_bookmarks(&self, book_id: String) -> ReaderResult<Vec<BookmarkItem>> {
        let db = self.db.lock().map_err(lock_err)?;
        db.list_bookmarks(&book_id)
    }

    pub fn delete_bookmark(&self, bookmark_id: String) -> ReaderResult<()> {
        let db = self.db.lock().map_err(lock_err)?;
        db.delete_bookmark(&bookmark_id)
    }

    pub fn list_replace_rules(&self) -> ReaderResult<Vec<ReplaceRuleItem>> {
        let db = self.db.lock().map_err(lock_err)?;
        db.list_replace_rules()
    }

    pub fn upsert_replace_rule(&self, rule: ReplaceRuleItem) -> ReaderResult<ReplaceRuleItem> {
        validate_rule(&rule.pattern, rule.is_regex)?;
        let db = self.db.lock().map_err(lock_err)?;
        db.upsert_replace_rule(rule)
    }

    pub fn delete_replace_rule(&self, rule_id: String) -> ReaderResult<()> {
        let db = self.db.lock().map_err(lock_err)?;
        db.delete_replace_rule(&rule_id)
    }

    pub fn clear_temp_cache(&self) -> ReaderResult<u32> {
        let db = self.db.lock().map_err(lock_err)?;
        db.clear_temp_cache()
    }

    pub fn clear_offline_cache(&self, book_id: Option<String>) -> ReaderResult<u32> {
        let db = self.db.lock().map_err(lock_err)?;
        db.clear_offline_cache(book_id.as_deref())
    }

    pub fn get_storage_stats(&self) -> ReaderResult<StorageStats> {
        let db = self.db.lock().map_err(lock_err)?;
        db.get_storage_stats()
    }

    pub fn list_provider_configs(&self) -> ReaderResult<Vec<ProviderConfigInfo>> {
        let db = self.db.lock().map_err(lock_err)?;
        db.list_provider_configs()
    }

    pub fn update_provider_endpoint(&self, provider_id: String, endpoint_url: String, enabled: bool) -> ReaderResult<()> {
        let db = self.db.lock().map_err(lock_err)?;
        db.update_provider_endpoint(&provider_id, &endpoint_url, enabled)
    }

    pub fn get_imported_books_dir(&self) -> String {
        self.imported_books_dir.to_string_lossy().to_string()
    }
}

fn lock_err<T>(e: std::sync::PoisonError<T>) -> ReaderError {
    ReaderError::Internal {
        message: format!("数据库锁异常: {e}"),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write;
    use tempfile::TempDir;
    use zip::write::SimpleFileOptions;
    use zip::ZipWriter;

    fn make_engine() -> (TempDir, CoreEngine) {
        let dir = TempDir::new().unwrap();
        let engine = CoreEngine::new(dir.path().to_string_lossy().to_string()).unwrap();
        (dir, engine)
    }

    #[test]
    fn shelf_unified_and_custom_filtering_works() {
        let (_dir, engine) = make_engine();
        let demo = engine.seed_demo_book().unwrap();
        let custom = engine.create_shelf("夜间精读".into()).unwrap();
        engine.set_book_shelves(demo.id.clone(), vec![custom.id.clone()]).unwrap();

        let all = engine.list_books(Some("sys_all".into()), None, BookSortOrder::RecentRead).unwrap();
        assert_eq!(all.len(), 1);
        let online = engine.list_books(Some("sys_online".into()), None, BookSortOrder::RecentRead).unwrap();
        assert_eq!(online.len(), 0);
        let local = engine.list_books(Some("sys_local".into()), None, BookSortOrder::RecentRead).unwrap();
        assert_eq!(local.len(), 1);
        let in_custom = engine.list_books(Some(custom.id.clone()), None, BookSortOrder::RecentRead).unwrap();
        assert_eq!(in_custom.len(), 1);

        let shelves = engine.list_shelves().unwrap();
        assert!(shelves.iter().any(|s| s.id == custom.id && s.book_count == 1));
    }

    #[test]
    fn txt_gb18030_detection_and_chapter_slicing() {
        let (dir, engine) = make_engine();
        let content = "序言\n这是一段简短的序言文字，用来测试前言切片保留。\n第一章 初遇\n风起青萍之末，少年走出山谷。\n第二章 远行\n天地广阔，星河长明。\n";
        let (encoded, _, _) = encoding_rs::GB18030.encode(content);
        let file_path = dir.path().join("gbk_novel.txt");
        std::fs::write(&file_path, encoded).unwrap();

        let book = engine
            .import_local_txt(file_path.to_string_lossy().to_string(), None, None)
            .unwrap();
        assert_eq!(book.total_chapters, 3);

        let ch1 = engine.load_chapter(book.id.clone(), 1).unwrap();
        assert_eq!(ch1.title, "第一章 初遇");
        assert!(ch1.plain_text.contains("少年走出山谷"));

        let ch2 = engine.load_chapter(book.id.clone(), 2).unwrap();
        assert!(ch2.plain_text.contains("星河长明"));
    }

    #[test]
    fn epub_parse_cover_and_chapter_blocks() {
        let (dir, engine) = make_engine();
        let epub_path = dir.path().join("sample.epub");
        let file = std::fs::File::create(&epub_path).unwrap();
        let mut zip = ZipWriter::new(file);
        let opts = SimpleFileOptions::default();

        zip.start_file("mimetype", opts).unwrap();
        zip.write_all(b"application/epub+zip").unwrap();

        zip.start_file("META-INF/container.xml", opts).unwrap();
        zip.write_all(
            br#"<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>"#,
        )
        .unwrap();

        zip.start_file("OEBPS/content.opf", opts).unwrap();
        zip.write_all(
            r#"<?xml version="1.0"?><package xmlns="http://www.idpf.org/2007/opf" version="3.0"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>测试 EPUB</dc:title><dc:creator>作者甲</dc:creator><dc:language>zh</dc:language></metadata><manifest><item id="ch1" href="ch1.xhtml" media-type="application/xhtml+xml"/><item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/><item id="cov" href="cover.png" media-type="image/png" properties="cover-image"/></manifest><spine toc="ncx"><itemref idref="ch1"/></spine></package>"#.as_bytes(),
        )
        .unwrap();

        zip.start_file("OEBPS/toc.ncx", opts).unwrap();
        zip.write_all(
            r#"<?xml version="1.0"?><ncx xmlns="http://www.daisy.org/z3986/2005/ncx/"><navMap><navPoint id="n1"><navLabel><text>卷一 启程</text></navLabel><content src="ch1.xhtml"/></navPoint></navMap></ncx>"#.as_bytes(),
        )
        .unwrap();

        zip.start_file("OEBPS/cover.png", opts).unwrap();
        zip.write_all(&[137, 80, 78, 71, 13, 10, 26, 10]).unwrap();

        zip.start_file("OEBPS/ch1.xhtml", opts).unwrap();
        zip.write_all(
            "<html><body><h1>启程</h1><p>第一段内容。</p><blockquote>一段引用。</blockquote></body></html>".as_bytes(),
        )
        .unwrap();
        zip.finish().unwrap();

        let book = engine
            .import_local_epub(epub_path.to_string_lossy().to_string(), None)
            .unwrap();
        assert_eq!(book.title, "测试 EPUB");
        assert_eq!(book.author, "作者甲");
        assert!(book.cover_local_path.is_some());
        assert_eq!(book.total_chapters, 1);

        let doc = engine.load_chapter(book.id.clone(), 0).unwrap();
        assert_eq!(doc.title, "卷一 启程");
        assert_eq!(doc.blocks.len(), 3);
        assert_eq!(doc.blocks[0].kind, ChapterBlockKind::Heading);
        assert_eq!(doc.blocks[2].kind, ChapterBlockKind::Quote);
    }

    #[test]
    fn tts_sentence_utf16_offsets_match_plain_text_with_cjk_and_emoji() {
        let blocks = vec![
            ChapterBlock {
                kind: ChapterBlockKind::Heading,
                level: 1,
                text: "第一章 🌅".into(),
                image_href: None,
                anchor_id: None,
            },
            ChapterBlock {
                kind: ChapterBlockKind::Paragraph,
                level: 0,
                text: "他说：“你好世界！”随后转身离开。".into(),
                image_href: None,
                anchor_id: None,
            },
        ];
        let plain = join_blocks_plain_text(&blocks);
        let plain_u16: Vec<u16> = plain.encode_utf16().collect();
        let sentences = split_blocks_to_sentences(&blocks);
        assert_eq!(sentences.len(), 3);

        for s in &sentences {
            let slice = String::from_utf16(&plain_u16[s.char_start as usize..s.char_end as usize]).unwrap();
            assert_eq!(slice, s.text);
        }
    }

    #[test]
    fn replace_rule_and_cache_layering_work() {
        let (_dir, engine) = make_engine();
        let book = engine.seed_demo_book().unwrap();

        engine
            .upsert_replace_rule(ReplaceRuleItem {
                id: "".into(),
                name: "替换测试".into(),
                pattern: "番茄悦读".into(),
                replacement: "阅读器".into(),
                is_regex: false,
                enabled: true,
                book_id: None,
            })
            .unwrap();

        let doc = engine.load_chapter(book.id.clone(), 0).unwrap();
        assert!(doc.plain_text.contains("欢迎使用「阅读器」"));

        // Temporary cache cleanup must NOT wipe offline pinned demo chapters.
        let cleared_temp = engine.clear_temp_cache().unwrap();
        assert_eq!(cleared_temp, 0);
        let stats = engine.get_storage_stats().unwrap();
        assert_eq!(stats.offline_cache_entries, 3);
    }
}
