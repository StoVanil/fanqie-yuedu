use std::path::Path;

use rusqlite::{params, Connection, OptionalExtension};
use uuid::Uuid;

use crate::error::{ReaderError, ReaderResult};
use crate::model::{
    now_millis, AudioProgress, BookSortOrder, BookSummary, BookmarkItem, ChapterBlock, ChapterMeta,
    MediaType, OriginType, ProviderConfigInfo, ReadingProgress, ReplaceRuleItem, ShelfFilterMode,
    ShelfInfo, StorageStats,
};
use crate::provider::default_provider_configs;

pub struct NewBookRecord {
    pub id: String,
    pub origin_type: OriginType,
    pub source_id: String,
    pub remote_book_id: Option<String>,
    pub local_path: Option<String>,
    pub encoding: Option<String>,
    pub media_type: MediaType,
    pub title: String,
    pub author: String,
    pub cover_url: Option<String>,
    pub cover_local_path: Option<String>,
    pub intro: String,
    pub language: Option<String>,
    pub chapters: Vec<NewChapterRecord>,
}

pub struct NewChapterRecord {
    pub index: u32,
    pub chapter_id: String,
    pub title: String,
    pub byte_start: u64,
    pub byte_end: u64,
    pub remote_url: Option<String>,
    pub audio_url: Option<String>,
}

pub struct Database {
    conn: Connection,
}

impl Database {
    pub fn open(db_path: &Path) -> ReaderResult<Self> {
        if let Some(parent) = db_path.parent() {
            std::fs::create_dir_all(parent)?;
        }
        let conn = Connection::open(db_path)?;
        conn.pragma_update(None, "journal_mode", "WAL")?;
        conn.pragma_update(None, "foreign_keys", "ON")?;
        let db = Self { conn };
        db.migrate()?;
        db.seed_defaults()?;
        Ok(db)
    }

    #[cfg(test)]
    pub fn open_in_memory() -> ReaderResult<Self> {
        let conn = Connection::open_in_memory()?;
        conn.pragma_update(None, "foreign_keys", "ON")?;
        let db = Self { conn };
        db.migrate()?;
        db.seed_defaults()?;
        Ok(db)
    }

    fn migrate(&self) -> ReaderResult<()> {
        self.conn.execute_batch(
            r#"
            CREATE TABLE IF NOT EXISTS books (
                id TEXT PRIMARY KEY,
                origin_type TEXT NOT NULL,
                source_id TEXT NOT NULL DEFAULT 'local',
                remote_book_id TEXT,
                local_path TEXT,
                encoding TEXT,
                media_type TEXT NOT NULL DEFAULT 'novel',
                title TEXT NOT NULL,
                author TEXT NOT NULL DEFAULT '',
                cover_url TEXT,
                cover_local_path TEXT,
                intro TEXT NOT NULL DEFAULT '',
                language TEXT,
                total_chapters INTEGER NOT NULL DEFAULT 0,
                added_at INTEGER NOT NULL,
                last_read_at INTEGER NOT NULL DEFAULT 0,
                pinned INTEGER NOT NULL DEFAULT 0,
                read_chapter_index INTEGER NOT NULL DEFAULT 0,
                read_char_offset INTEGER NOT NULL DEFAULT 0,
                read_page_hint_json TEXT,
                audio_chapter_index INTEGER NOT NULL DEFAULT 0,
                audio_position_ms INTEGER NOT NULL DEFAULT 0
            );

            CREATE TABLE IF NOT EXISTS shelves (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                filter_mode TEXT NOT NULL,
                sort_order INTEGER NOT NULL DEFAULT 0,
                is_system INTEGER NOT NULL DEFAULT 0
            );

            CREATE TABLE IF NOT EXISTS book_shelf_links (
                book_id TEXT NOT NULL,
                shelf_id TEXT NOT NULL,
                PRIMARY KEY (book_id, shelf_id),
                FOREIGN KEY (book_id) REFERENCES books(id) ON DELETE CASCADE,
                FOREIGN KEY (shelf_id) REFERENCES shelves(id) ON DELETE CASCADE
            );

            CREATE TABLE IF NOT EXISTS chapters (
                book_id TEXT NOT NULL,
                idx INTEGER NOT NULL,
                chapter_id TEXT NOT NULL,
                title TEXT NOT NULL,
                byte_start INTEGER NOT NULL DEFAULT 0,
                byte_end INTEGER NOT NULL DEFAULT 0,
                remote_url TEXT,
                audio_url TEXT,
                is_cached INTEGER NOT NULL DEFAULT 0,
                is_offline_pinned INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY (book_id, idx),
                FOREIGN KEY (book_id) REFERENCES books(id) ON DELETE CASCADE
            );

            CREATE TABLE IF NOT EXISTS chapter_contents (
                book_id TEXT NOT NULL,
                idx INTEGER NOT NULL,
                blocks_json TEXT NOT NULL,
                byte_size INTEGER NOT NULL DEFAULT 0,
                cached_at INTEGER NOT NULL,
                is_temporary INTEGER NOT NULL DEFAULT 1,
                PRIMARY KEY (book_id, idx),
                FOREIGN KEY (book_id) REFERENCES books(id) ON DELETE CASCADE
            );

            CREATE TABLE IF NOT EXISTS bookmarks (
                id TEXT PRIMARY KEY,
                book_id TEXT NOT NULL,
                chapter_index INTEGER NOT NULL,
                chapter_title TEXT NOT NULL,
                char_offset INTEGER NOT NULL,
                snippet TEXT NOT NULL,
                note TEXT,
                created_at INTEGER NOT NULL,
                FOREIGN KEY (book_id) REFERENCES books(id) ON DELETE CASCADE
            );

            CREATE TABLE IF NOT EXISTS replace_rules (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                pattern TEXT NOT NULL,
                replacement TEXT NOT NULL,
                is_regex INTEGER NOT NULL DEFAULT 0,
                enabled INTEGER NOT NULL DEFAULT 1,
                book_id TEXT
            );

            CREATE TABLE IF NOT EXISTS provider_configs (
                provider_id TEXT PRIMARY KEY,
                display_name TEXT NOT NULL,
                endpoint_url TEXT NOT NULL,
                enabled INTEGER NOT NULL DEFAULT 0,
                status_label TEXT NOT NULL
            );
            "#,
        )?;
        Ok(())
    }

    fn seed_defaults(&self) -> ReaderResult<()> {
        let system_shelves = [
            ("sys_all", "全部同架", ShelfFilterMode::All, 0u32),
            ("sys_online", "在线书架", ShelfFilterMode::OnlineOnly, 1u32),
            ("sys_local", "本地书库", ShelfFilterMode::LocalOnly, 2u32),
        ];
        for (id, name, mode, order) in system_shelves {
            self.conn.execute(
                "INSERT OR IGNORE INTO shelves (id, name, filter_mode, sort_order, is_system) VALUES (?1, ?2, ?3, ?4, 1)",
                params![id, name, mode.as_str(), order],
            )?;
        }

        for cfg in default_provider_configs() {
            self.conn.execute(
                "INSERT OR IGNORE INTO provider_configs (provider_id, display_name, endpoint_url, enabled, status_label) VALUES (?1, ?2, ?3, ?4, ?5)",
                params![
                    cfg.provider_id,
                    cfg.display_name,
                    cfg.endpoint_url,
                    if cfg.enabled { 1 } else { 0 },
                    cfg.status_label
                ],
            )?;
        }
        Ok(())
    }

    pub fn insert_book(&mut self, record: NewBookRecord) -> ReaderResult<BookSummary> {
        let now = now_millis();
        let total = record.chapters.len() as u32;
        let tx = self.conn.transaction()?;
        tx.execute(
            r#"
            INSERT INTO books (
                id, origin_type, source_id, remote_book_id, local_path, encoding,
                media_type, title, author, cover_url, cover_local_path, intro,
                language, total_chapters, added_at, last_read_at
            ) VALUES (?1,?2,?3,?4,?5,?6,?7,?8,?9,?10,?11,?12,?13,?14,?15,?15)
            "#,
            params![
                record.id,
                record.origin_type.as_str(),
                record.source_id,
                record.remote_book_id,
                record.local_path,
                record.encoding,
                record.media_type.as_str(),
                record.title,
                record.author,
                record.cover_url,
                record.cover_local_path,
                record.intro,
                record.language,
                total,
                now,
            ],
        )?;
        {
            let mut stmt = tx.prepare(
                r#"
                INSERT INTO chapters (book_id, idx, chapter_id, title, byte_start, byte_end, remote_url, audio_url)
                VALUES (?1,?2,?3,?4,?5,?6,?7,?8)
                "#,
            )?;
            for ch in &record.chapters {
                stmt.execute(params![
                    record.id,
                    ch.index,
                    ch.chapter_id,
                    ch.title,
                    ch.byte_start as i64,
                    ch.byte_end as i64,
                    ch.remote_url,
                    ch.audio_url,
                ])?;
            }
        }
        tx.commit()?;
        self.get_book(&record.id)
    }

    pub fn get_book(&self, book_id: &str) -> ReaderResult<BookSummary> {
        let mut stmt = self.conn.prepare(
            r#"
            SELECT id, origin_type, source_id, media_type, title, author, cover_url, cover_local_path,
                   intro, language, total_chapters, added_at, last_read_at, pinned,
                   read_chapter_index, read_char_offset, read_page_hint_json,
                   audio_chapter_index, audio_position_ms
            FROM books WHERE id = ?1
            "#,
        )?;
        let mut book = stmt
            .query_row(params![book_id], row_to_book_summary)
            .optional()?
            .ok_or_else(|| ReaderError::NotFound {
                message: format!("未找到书籍: {book_id}"),
            })?;
        book.shelf_ids = self.get_book_shelf_ids(&book.id)?;
        Ok(book)
    }

    pub fn get_book_local_info(&self, book_id: &str) -> ReaderResult<(OriginType, Option<String>, Option<String>)> {
        self.conn
            .query_row(
                "SELECT origin_type, local_path, encoding FROM books WHERE id = ?1",
                params![book_id],
                |r| {
                    let ot: String = r.get(0)?;
                    let p: Option<String> = r.get(1)?;
                    let enc: Option<String> = r.get(2)?;
                    Ok((OriginType::from_db(&ot), p, enc))
                },
            )
            .optional()?
            .ok_or_else(|| ReaderError::NotFound {
                message: format!("未找到书籍: {book_id}"),
            })
    }

    pub fn list_books(
        &self,
        shelf_id: Option<&str>,
        query: Option<&str>,
        sort_order: BookSortOrder,
    ) -> ReaderResult<Vec<BookSummary>> {
        let mode = if let Some(sid) = shelf_id {
            self.conn
                .query_row(
                    "SELECT filter_mode FROM shelves WHERE id = ?1",
                    params![sid],
                    |r| r.get::<_, String>(0),
                )
                .optional()?
                .map(|s| ShelfFilterMode::from_db(&s))
                .unwrap_or(ShelfFilterMode::All)
        } else {
            ShelfFilterMode::All
        };

        let mut sql = String::from(
            r#"
            SELECT b.id, b.origin_type, b.source_id, b.media_type, b.title, b.author,
                   b.cover_url, b.cover_local_path, b.intro, b.language, b.total_chapters,
                   b.added_at, b.last_read_at, b.pinned, b.read_chapter_index,
                   b.read_char_offset, b.read_page_hint_json, b.audio_chapter_index,
                   b.audio_position_ms
            FROM books b
            "#,
        );
        let mut wheres = Vec::new();
        let mut bind_params: Vec<String> = Vec::new();

        match mode {
            ShelfFilterMode::All => {}
            ShelfFilterMode::LocalOnly => {
                wheres.push("b.origin_type IN ('local_txt', 'local_epub')".to_string());
            }
            ShelfFilterMode::OnlineOnly => {
                wheres.push("b.origin_type IN ('fanqie', 'legado', 'zip_plugin')".to_string());
            }
            ShelfFilterMode::Custom => {
                if let Some(sid) = shelf_id {
                    sql.push_str("INNER JOIN book_shelf_links l ON l.book_id = b.id ");
                    bind_params.push(sid.to_string());
                    wheres.push(format!("l.shelf_id = ?{}", bind_params.len()));
                }
            }
        }

        if let Some(q) = query.map(|s| s.trim()).filter(|s| !s.is_empty()) {
            let pattern = format!("%{q}%");
            bind_params.push(pattern.clone());
            let p1 = bind_params.len();
            bind_params.push(pattern);
            let p2 = bind_params.len();
            wheres.push(format!("(b.title LIKE ?{p1} OR b.author LIKE ?{p2})"));
        }

        if !wheres.is_empty() {
            sql.push_str("WHERE ");
            sql.push_str(&wheres.join(" AND "));
            sql.push(' ');
        }

        sql.push_str(match sort_order {
            BookSortOrder::RecentRead => "ORDER BY b.pinned DESC, b.last_read_at DESC, b.added_at DESC",
            BookSortOrder::Title => "ORDER BY b.pinned DESC, b.title ASC",
            BookSortOrder::AddedTime => "ORDER BY b.pinned DESC, b.added_at DESC",
        });

        let mut stmt = self.conn.prepare(&sql)?;
        let rows = stmt.query_map(rusqlite::params_from_iter(bind_params.iter()), row_to_book_summary)?;
        let mut books = Vec::new();
        for row in rows {
            let mut b = row?;
            b.shelf_ids = self.get_book_shelf_ids(&b.id)?;
            books.push(b);
        }
        Ok(books)
    }

    pub fn delete_book(&self, book_id: &str) -> ReaderResult<()> {
        let cover_path: Option<String> = self
            .conn
            .query_row("SELECT cover_local_path FROM books WHERE id = ?1", params![book_id], |r| r.get(0))
            .optional()?
            .flatten();
        let local_path: Option<String> = self
            .conn
            .query_row("SELECT local_path FROM books WHERE id = ?1", params![book_id], |r| r.get(0))
            .optional()?
            .flatten();
        self.conn.execute("DELETE FROM books WHERE id = ?1", params![book_id])?;
        if let Some(p) = cover_path {
            let _ = std::fs::remove_file(p);
        }
        // Only remove app-managed copied files (not arbitrary external files)
        if let Some(p) = local_path {
            if p.contains("imported_books") {
                let _ = std::fs::remove_file(p);
            }
        }
        Ok(())
    }

    pub fn set_book_pinned(&self, book_id: &str, pinned: bool) -> ReaderResult<()> {
        self.conn.execute(
            "UPDATE books SET pinned = ?1 WHERE id = ?2",
            params![if pinned { 1 } else { 0 }, book_id],
        )?;
        Ok(())
    }

    pub fn list_shelves(&self) -> ReaderResult<Vec<ShelfInfo>> {
        let mut stmt = self.conn.prepare(
            "SELECT id, name, filter_mode, sort_order, is_system FROM shelves ORDER BY is_system DESC, sort_order ASC, name ASC",
        )?;
        let rows = stmt.query_map([], |r| {
            Ok((
                r.get::<_, String>(0)?,
                r.get::<_, String>(1)?,
                ShelfFilterMode::from_db(&r.get::<_, String>(2)?),
                r.get::<_, u32>(3)?,
                r.get::<_, i64>(4)? != 0,
            ))
        })?;
        let mut out = Vec::new();
        for row in rows {
            let (id, name, filter_mode, sort_order, is_system) = row?;
            let book_count = match filter_mode {
                ShelfFilterMode::All => self.count_sql("SELECT COUNT(*) FROM books")?,
                ShelfFilterMode::LocalOnly => {
                    self.count_sql("SELECT COUNT(*) FROM books WHERE origin_type IN ('local_txt', 'local_epub')")?
                }
                ShelfFilterMode::OnlineOnly => {
                    self.count_sql("SELECT COUNT(*) FROM books WHERE origin_type IN ('fanqie', 'legado', 'zip_plugin')")?
                }
                ShelfFilterMode::Custom => self.conn.query_row(
                    "SELECT COUNT(*) FROM book_shelf_links WHERE shelf_id = ?1",
                    params![id],
                    |r| r.get::<_, u32>(0),
                )?,
            };
            out.push(ShelfInfo {
                id,
                name,
                filter_mode,
                sort_order,
                is_system,
                book_count,
            });
        }
        Ok(out)
    }

    pub fn create_shelf(&self, name: &str) -> ReaderResult<ShelfInfo> {
        let trimmed = name.trim();
        if trimmed.is_empty() {
            return Err(ReaderError::InvalidInput {
                message: "书架名称不能为空".into(),
            });
        }
        let id = format!("shelf_{}", Uuid::new_v4().simple());
        let next_order: u32 = self
            .conn
            .query_row("SELECT COALESCE(MAX(sort_order), 0) + 1 FROM shelves", [], |r| r.get(0))?;
        self.conn.execute(
            "INSERT INTO shelves (id, name, filter_mode, sort_order, is_system) VALUES (?1, ?2, 'custom', ?3, 0)",
            params![id, trimmed, next_order],
        )?;
        Ok(ShelfInfo {
            id,
            name: trimmed.to_string(),
            filter_mode: ShelfFilterMode::Custom,
            sort_order: next_order,
            is_system: false,
            book_count: 0,
        })
    }

    pub fn delete_shelf(&self, shelf_id: &str) -> ReaderResult<()> {
        let is_system: Option<i64> = self
            .conn
            .query_row("SELECT is_system FROM shelves WHERE id = ?1", params![shelf_id], |r| r.get(0))
            .optional()?;
        if is_system == Some(1) {
            return Err(ReaderError::InvalidInput {
                message: "系统默认书架不可删除".into(),
            });
        }
        self.conn.execute("DELETE FROM shelves WHERE id = ?1", params![shelf_id])?;
        Ok(())
    }

    pub fn set_book_shelves(&mut self, book_id: &str, shelf_ids: &[String]) -> ReaderResult<()> {
        let tx = self.conn.transaction()?;
        tx.execute("DELETE FROM book_shelf_links WHERE book_id = ?1", params![book_id])?;
        for sid in shelf_ids {
            tx.execute(
                "INSERT OR IGNORE INTO book_shelf_links (book_id, shelf_id) VALUES (?1, ?2)",
                params![book_id, sid],
            )?;
        }
        tx.commit()?;
        Ok(())
    }

    fn get_book_shelf_ids(&self, book_id: &str) -> ReaderResult<Vec<String>> {
        let mut stmt = self
            .conn
            .prepare("SELECT shelf_id FROM book_shelf_links WHERE book_id = ?1")?;
        let rows = stmt.query_map(params![book_id], |r| r.get::<_, String>(0))?;
        let mut ids = Vec::new();
        for r in rows {
            ids.push(r?);
        }
        Ok(ids)
    }

    pub fn list_chapters(&self, book_id: &str) -> ReaderResult<Vec<ChapterMeta>> {
        let mut stmt = self.conn.prepare(
            r#"
            SELECT idx, chapter_id, title, byte_start, byte_end, remote_url, audio_url, is_cached, is_offline_pinned
            FROM chapters WHERE book_id = ?1 ORDER BY idx ASC
            "#,
        )?;
        let rows = stmt.query_map(params![book_id], |r| {
            Ok(ChapterMeta {
                index: r.get(0)?,
                chapter_id: r.get(1)?,
                title: r.get(2)?,
                byte_start: r.get::<_, i64>(3)?.max(0) as u64,
                byte_end: r.get::<_, i64>(4)?.max(0) as u64,
                remote_url: r.get(5)?,
                audio_url: r.get(6)?,
                is_cached: r.get::<_, i64>(7)? != 0,
                is_offline_pinned: r.get::<_, i64>(8)? != 0,
            })
        })?;
        let mut out = Vec::new();
        for r in rows {
            out.push(r?);
        }
        Ok(out)
    }

    pub fn get_chapter_meta(&self, book_id: &str, chapter_index: u32) -> ReaderResult<ChapterMeta> {
        self.conn
            .query_row(
                r#"
                SELECT idx, chapter_id, title, byte_start, byte_end, remote_url, audio_url, is_cached, is_offline_pinned
                FROM chapters WHERE book_id = ?1 AND idx = ?2
                "#,
                params![book_id, chapter_index],
                |r| {
                    Ok(ChapterMeta {
                        index: r.get(0)?,
                        chapter_id: r.get(1)?,
                        title: r.get(2)?,
                        byte_start: r.get::<_, i64>(3)?.max(0) as u64,
                        byte_end: r.get::<_, i64>(4)?.max(0) as u64,
                        remote_url: r.get(5)?,
                        audio_url: r.get(6)?,
                        is_cached: r.get::<_, i64>(7)? != 0,
                        is_offline_pinned: r.get::<_, i64>(8)? != 0,
                    })
                },
            )
            .optional()?
            .ok_or_else(|| ReaderError::NotFound {
                message: format!("未找到章节: {book_id}#{chapter_index}"),
            })
    }

    pub fn save_chapter_content(
        &self,
        book_id: &str,
        chapter_index: u32,
        blocks: &[ChapterBlock],
        is_temporary: bool,
    ) -> ReaderResult<()> {
        let json = serde_json::to_string(blocks)?;
        let size = json.len() as i64;
        self.conn.execute(
            r#"
            INSERT INTO chapter_contents (book_id, idx, blocks_json, byte_size, cached_at, is_temporary)
            VALUES (?1, ?2, ?3, ?4, ?5, ?6)
            ON CONFLICT(book_id, idx) DO UPDATE SET
                blocks_json = excluded.blocks_json,
                byte_size = excluded.byte_size,
                cached_at = excluded.cached_at,
                is_temporary = excluded.is_temporary
            "#,
            params![
                book_id,
                chapter_index,
                json,
                size,
                now_millis(),
                if is_temporary { 1 } else { 0 }
            ],
        )?;
        self.conn.execute(
            "UPDATE chapters SET is_cached = 1, is_offline_pinned = ?3 WHERE book_id = ?1 AND idx = ?2",
            params![book_id, chapter_index, if is_temporary { 0 } else { 1 }],
        )?;
        Ok(())
    }

    pub fn get_cached_chapter_blocks(&self, book_id: &str, chapter_index: u32) -> ReaderResult<Option<Vec<ChapterBlock>>> {
        let json: Option<String> = self
            .conn
            .query_row(
                "SELECT blocks_json FROM chapter_contents WHERE book_id = ?1 AND idx = ?2",
                params![book_id, chapter_index],
                |r| r.get(0),
            )
            .optional()?;
        match json {
            Some(j) => Ok(Some(serde_json::from_str(&j)?)),
            None => Ok(None),
        }
    }

    pub fn save_reading_progress(&self, p: &ReadingProgress) -> ReaderResult<()> {
        self.conn.execute(
            r#"
            UPDATE books SET
                read_chapter_index = ?1,
                read_char_offset = ?2,
                read_page_hint_json = ?3,
                last_read_at = ?4
            WHERE id = ?5
            "#,
            params![p.chapter_index, p.char_offset, p.page_hint_json, now_millis(), p.book_id],
        )?;
        Ok(())
    }

    pub fn save_audio_progress(&self, p: &AudioProgress) -> ReaderResult<()> {
        self.conn.execute(
            r#"
            UPDATE books SET
                audio_chapter_index = ?1,
                audio_position_ms = ?2,
                last_read_at = ?3
            WHERE id = ?4
            "#,
            params![p.chapter_index, p.position_ms, now_millis(), p.book_id],
        )?;
        Ok(())
    }

    pub fn add_bookmark(
        &self,
        book_id: &str,
        chapter_index: u32,
        chapter_title: &str,
        char_offset: u32,
        snippet: &str,
        note: Option<&str>,
    ) -> ReaderResult<BookmarkItem> {
        let item = BookmarkItem {
            id: format!("bm_{}", Uuid::new_v4().simple()),
            book_id: book_id.to_string(),
            chapter_index,
            chapter_title: chapter_title.to_string(),
            char_offset,
            snippet: snippet.to_string(),
            note: note.map(|s| s.to_string()),
            created_at: now_millis(),
        };
        self.conn.execute(
            r#"
            INSERT INTO bookmarks (id, book_id, chapter_index, chapter_title, char_offset, snippet, note, created_at)
            VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8)
            "#,
            params![
                item.id,
                item.book_id,
                item.chapter_index,
                item.chapter_title,
                item.char_offset,
                item.snippet,
                item.note,
                item.created_at
            ],
        )?;
        Ok(item)
    }

    pub fn list_bookmarks(&self, book_id: &str) -> ReaderResult<Vec<BookmarkItem>> {
        let mut stmt = self.conn.prepare(
            "SELECT id, book_id, chapter_index, chapter_title, char_offset, snippet, note, created_at FROM bookmarks WHERE book_id = ?1 ORDER BY chapter_index ASC, char_offset ASC",
        )?;
        let rows = stmt.query_map(params![book_id], |r| {
            Ok(BookmarkItem {
                id: r.get(0)?,
                book_id: r.get(1)?,
                chapter_index: r.get(2)?,
                chapter_title: r.get(3)?,
                char_offset: r.get(4)?,
                snippet: r.get(5)?,
                note: r.get(6)?,
                created_at: r.get(7)?,
            })
        })?;
        let mut out = Vec::new();
        for r in rows {
            out.push(r?);
        }
        Ok(out)
    }

    pub fn delete_bookmark(&self, bookmark_id: &str) -> ReaderResult<()> {
        self.conn.execute("DELETE FROM bookmarks WHERE id = ?1", params![bookmark_id])?;
        Ok(())
    }

    pub fn list_replace_rules(&self) -> ReaderResult<Vec<ReplaceRuleItem>> {
        let mut stmt = self.conn.prepare(
            "SELECT id, name, pattern, replacement, is_regex, enabled, book_id FROM replace_rules ORDER BY name ASC",
        )?;
        let rows = stmt.query_map([], |r| {
            Ok(ReplaceRuleItem {
                id: r.get(0)?,
                name: r.get(1)?,
                pattern: r.get(2)?,
                replacement: r.get(3)?,
                is_regex: r.get::<_, i64>(4)? != 0,
                enabled: r.get::<_, i64>(5)? != 0,
                book_id: r.get(6)?,
            })
        })?;
        let mut out = Vec::new();
        for r in rows {
            out.push(r?);
        }
        Ok(out)
    }

    pub fn upsert_replace_rule(&self, rule: ReplaceRuleItem) -> ReaderResult<ReplaceRuleItem> {
        let id = if rule.id.trim().is_empty() {
            format!("rr_{}", Uuid::new_v4().simple())
        } else {
            rule.id
        };
        let saved = ReplaceRuleItem { id, ..rule };
        self.conn.execute(
            r#"
            INSERT INTO replace_rules (id, name, pattern, replacement, is_regex, enabled, book_id)
            VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7)
            ON CONFLICT(id) DO UPDATE SET
                name = excluded.name,
                pattern = excluded.pattern,
                replacement = excluded.replacement,
                is_regex = excluded.is_regex,
                enabled = excluded.enabled,
                book_id = excluded.book_id
            "#,
            params![
                saved.id,
                saved.name,
                saved.pattern,
                saved.replacement,
                if saved.is_regex { 1 } else { 0 },
                if saved.enabled { 1 } else { 0 },
                saved.book_id
            ],
        )?;
        Ok(saved)
    }

    pub fn delete_replace_rule(&self, rule_id: &str) -> ReaderResult<()> {
        self.conn.execute("DELETE FROM replace_rules WHERE id = ?1", params![rule_id])?;
        Ok(())
    }

    pub fn clear_temp_cache(&self) -> ReaderResult<u32> {
        let affected = self.conn.execute(
            "DELETE FROM chapter_contents WHERE is_temporary = 1",
            [],
        )?;
        self.conn.execute(
            "UPDATE chapters SET is_cached = 0 WHERE is_offline_pinned = 0",
            [],
        )?;
        Ok(affected as u32)
    }

    pub fn clear_offline_cache(&self, book_id: Option<&str>) -> ReaderResult<u32> {
        let affected = if let Some(bid) = book_id {
            let n = self.conn.execute(
                "DELETE FROM chapter_contents WHERE book_id = ?1 AND is_temporary = 0",
                params![bid],
            )?;
            self.conn.execute(
                "UPDATE chapters SET is_cached = 0, is_offline_pinned = 0 WHERE book_id = ?1 AND is_offline_pinned = 1",
                params![bid],
            )?;
            n
        } else {
            let n = self.conn.execute(
                "DELETE FROM chapter_contents WHERE is_temporary = 0",
                [],
            )?;
            self.conn.execute(
                "UPDATE chapters SET is_cached = 0, is_offline_pinned = 0 WHERE is_offline_pinned = 1",
                [],
            )?;
            n
        };
        Ok(affected as u32)
    }

    pub fn get_storage_stats(&self) -> ReaderResult<StorageStats> {
        let book_count = self.count_sql("SELECT COUNT(*) FROM books")?;
        let local_book_count =
            self.count_sql("SELECT COUNT(*) FROM books WHERE origin_type IN ('local_txt', 'local_epub')")?;
        let online_book_count = book_count.saturating_sub(local_book_count);
        let chapter_count = self.count_sql("SELECT COUNT(*) FROM chapters")?;
        let (temp_entries, temp_bytes): (u32, i64) = self.conn.query_row(
            "SELECT COUNT(*), COALESCE(SUM(byte_size), 0) FROM chapter_contents WHERE is_temporary = 1",
            [],
            |r| Ok((r.get(0)?, r.get(1)?)),
        )?;
        let (offline_entries, offline_bytes): (u32, i64) = self.conn.query_row(
            "SELECT COUNT(*), COALESCE(SUM(byte_size), 0) FROM chapter_contents WHERE is_temporary = 0",
            [],
            |r| Ok((r.get(0)?, r.get(1)?)),
        )?;
        Ok(StorageStats {
            book_count,
            local_book_count,
            online_book_count,
            chapter_count,
            temp_cache_bytes: temp_bytes.max(0) as u64,
            offline_cache_bytes: offline_bytes.max(0) as u64,
            temp_cache_entries: temp_entries,
            offline_cache_entries: offline_entries,
        })
    }

    pub fn list_provider_configs(&self) -> ReaderResult<Vec<ProviderConfigInfo>> {
        let mut stmt = self.conn.prepare(
            "SELECT provider_id, display_name, endpoint_url, enabled, status_label FROM provider_configs ORDER BY provider_id ASC",
        )?;
        let rows = stmt.query_map([], |r| {
            Ok(ProviderConfigInfo {
                provider_id: r.get(0)?,
                display_name: r.get(1)?,
                endpoint_url: r.get(2)?,
                enabled: r.get::<_, i64>(3)? != 0,
                status_label: r.get(4)?,
            })
        })?;
        let mut out = Vec::new();
        for r in rows {
            out.push(r?);
        }
        Ok(out)
    }

    pub fn update_provider_endpoint(&self, provider_id: &str, endpoint_url: &str, enabled: bool) -> ReaderResult<()> {
        self.conn.execute(
            "UPDATE provider_configs SET endpoint_url = ?1, enabled = ?2 WHERE provider_id = ?3",
            params![endpoint_url.trim(), if enabled { 1 } else { 0 }, provider_id],
        )?;
        Ok(())
    }

    fn count_sql(&self, sql: &str) -> ReaderResult<u32> {
        Ok(self.conn.query_row(sql, [], |r| r.get::<_, u32>(0))?)
    }
}

fn row_to_book_summary(r: &rusqlite::Row<'_>) -> rusqlite::Result<BookSummary> {
    Ok(BookSummary {
        id: r.get(0)?,
        origin_type: OriginType::from_db(&r.get::<_, String>(1)?),
        source_id: r.get(2)?,
        media_type: MediaType::from_db(&r.get::<_, String>(3)?),
        title: r.get(4)?,
        author: r.get(5)?,
        cover_url: r.get(6)?,
        cover_local_path: r.get(7)?,
        intro: r.get(8)?,
        language: r.get(9)?,
        total_chapters: r.get(10)?,
        added_at: r.get(11)?,
        last_read_at: r.get(12)?,
        pinned: r.get::<_, i64>(13)? != 0,
        read_chapter_index: r.get(14)?,
        read_char_offset: r.get(15)?,
        read_page_hint_json: r.get(16)?,
        audio_chapter_index: r.get(17)?,
        audio_position_ms: r.get(18)?,
        shelf_ids: Vec::new(),
    })
}
