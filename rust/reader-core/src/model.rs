use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, uniffi::Enum)]
pub enum OriginType {
    LocalTxt,
    LocalEpub,
    Fanqie,
    Legado,
    ZipPlugin,
}

impl OriginType {
    pub fn as_str(&self) -> &'static str {
        match self {
            OriginType::LocalTxt => "local_txt",
            OriginType::LocalEpub => "local_epub",
            OriginType::Fanqie => "fanqie",
            OriginType::Legado => "legado",
            OriginType::ZipPlugin => "zip_plugin",
        }
    }

    pub fn from_db(s: &str) -> Self {
        match s {
            "local_txt" => OriginType::LocalTxt,
            "local_epub" => OriginType::LocalEpub,
            "fanqie" => OriginType::Fanqie,
            "legado" => OriginType::Legado,
            "zip_plugin" => OriginType::ZipPlugin,
            _ => OriginType::LocalTxt,
        }
    }

    pub fn is_local(&self) -> bool {
        matches!(self, OriginType::LocalTxt | OriginType::LocalEpub)
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, uniffi::Enum)]
pub enum MediaType {
    Novel,
    Audiobook,
    Hybrid,
}

impl MediaType {
    pub fn as_str(&self) -> &'static str {
        match self {
            MediaType::Novel => "novel",
            MediaType::Audiobook => "audiobook",
            MediaType::Hybrid => "hybrid",
        }
    }

    pub fn from_db(s: &str) -> Self {
        match s {
            "audiobook" => MediaType::Audiobook,
            "hybrid" => MediaType::Hybrid,
            _ => MediaType::Novel,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, uniffi::Enum)]
pub enum ShelfFilterMode {
    All,
    OnlineOnly,
    LocalOnly,
    Custom,
}

impl ShelfFilterMode {
    pub fn as_str(&self) -> &'static str {
        match self {
            ShelfFilterMode::All => "all",
            ShelfFilterMode::OnlineOnly => "online_only",
            ShelfFilterMode::LocalOnly => "local_only",
            ShelfFilterMode::Custom => "custom",
        }
    }

    pub fn from_db(s: &str) -> Self {
        match s {
            "online_only" => ShelfFilterMode::OnlineOnly,
            "local_only" => ShelfFilterMode::LocalOnly,
            "custom" => ShelfFilterMode::Custom,
            _ => ShelfFilterMode::All,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum BookSortOrder {
    RecentRead,
    Title,
    AddedTime,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Enum)]
pub enum ChapterBlockKind {
    Heading,
    Paragraph,
    Quote,
    Image,
    Footnote,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
pub struct ChapterBlock {
    pub kind: ChapterBlockKind,
    pub level: u32,
    pub text: String,
    pub image_href: Option<String>,
    pub anchor_id: Option<String>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct BookSummary {
    pub id: String,
    pub origin_type: OriginType,
    pub source_id: String,
    pub media_type: MediaType,
    pub title: String,
    pub author: String,
    pub cover_url: Option<String>,
    pub cover_local_path: Option<String>,
    pub intro: String,
    pub language: Option<String>,
    pub total_chapters: u32,
    pub added_at: i64,
    pub last_read_at: i64,
    pub pinned: bool,
    pub read_chapter_index: u32,
    pub read_char_offset: u32,
    pub read_page_hint_json: Option<String>,
    pub audio_chapter_index: u32,
    pub audio_position_ms: i64,
    pub shelf_ids: Vec<String>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct ShelfInfo {
    pub id: String,
    pub name: String,
    pub filter_mode: ShelfFilterMode,
    pub sort_order: u32,
    pub is_system: bool,
    pub book_count: u32,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct ChapterMeta {
    pub index: u32,
    pub chapter_id: String,
    pub title: String,
    pub byte_start: u64,
    pub byte_end: u64,
    pub remote_url: Option<String>,
    pub audio_url: Option<String>,
    pub is_cached: bool,
    pub is_offline_pinned: bool,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct ChapterDocument {
    pub book_id: String,
    pub chapter_index: u32,
    pub title: String,
    pub blocks: Vec<ChapterBlock>,
    /// Joined canonical plain text using `\n` between blocks (exact basis for UTF-16 char offsets).
    pub plain_text: String,
    pub total_chapters: u32,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct TtsSentence {
    pub index: u32,
    pub block_index: u32,
    pub text: String,
    /// Inclusive UTF-16 code unit offset in `ChapterDocument.plain_text`.
    pub char_start: u32,
    /// Exclusive UTF-16 code unit offset in `ChapterDocument.plain_text`.
    pub char_end: u32,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct BookmarkItem {
    pub id: String,
    pub book_id: String,
    pub chapter_index: u32,
    pub chapter_title: String,
    pub char_offset: u32,
    pub snippet: String,
    pub note: Option<String>,
    pub created_at: i64,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct ReplaceRuleItem {
    pub id: String,
    pub name: String,
    pub pattern: String,
    pub replacement: String,
    pub is_regex: bool,
    pub enabled: bool,
    pub book_id: Option<String>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct ReadingProgress {
    pub book_id: String,
    pub chapter_index: u32,
    pub char_offset: u32,
    pub page_hint_json: Option<String>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct AudioProgress {
    pub book_id: String,
    pub chapter_index: u32,
    pub position_ms: i64,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct StorageStats {
    pub book_count: u32,
    pub local_book_count: u32,
    pub online_book_count: u32,
    pub chapter_count: u32,
    pub temp_cache_bytes: u64,
    pub offline_cache_bytes: u64,
    pub temp_cache_entries: u32,
    pub offline_cache_entries: u32,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct ProviderConfigInfo {
    pub provider_id: String,
    pub display_name: String,
    pub endpoint_url: String,
    pub enabled: bool,
    pub status_label: String,
}

/// Builds canonical plain text from structured blocks.
/// Each block is separated by a single `\n`. Image blocks contribute an empty placeholder line
/// unless they carry alt text so offsets remain stable.
pub fn join_blocks_plain_text(blocks: &[ChapterBlock]) -> String {
    let mut out = String::new();
    for (i, b) in blocks.iter().enumerate() {
        if i > 0 {
            out.push('\n');
        }
        out.push_str(&b.text);
    }
    out
}

pub fn now_millis() -> i64 {
    use std::time::{SystemTime, UNIX_EPOCH};
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis() as i64)
        .unwrap_or(0)
}
