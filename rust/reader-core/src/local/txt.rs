use std::fs::File;
use std::io::{Read, Seek, SeekFrom};
use std::path::Path;

use chardetng::EncodingDetector;
use encoding_rs::Encoding;
use regex::Regex;

use crate::error::{ReaderError, ReaderResult};
use crate::model::{ChapterBlock, ChapterBlockKind};

const SAMPLE_BYTES: usize = 64 * 1024;
const FALLBACK_CHUNK_BYTES: u64 = 8000;

#[derive(Debug, Clone)]
pub struct TxtChapterSlice {
    pub index: u32,
    pub title: String,
    pub byte_start: u64,
    pub byte_end: u64,
}

#[derive(Debug, Clone)]
pub struct TxtIndexResult {
    pub title: String,
    pub encoding_label: String,
    pub chapters: Vec<TxtChapterSlice>,
    pub total_bytes: u64,
}

pub fn detect_encoding_from_file(path: &Path) -> ReaderResult<&'static Encoding> {
    let mut file = File::open(path)?;
    let mut buf = vec![0u8; SAMPLE_BYTES];
    let n = file.read(&mut buf)?;
    buf.truncate(n);
    Ok(detect_encoding_from_bytes(&buf))
}

pub fn detect_encoding_from_bytes(bytes: &[u8]) -> &'static Encoding {
    if bytes.starts_with(&[0xEF, 0xBB, 0xBF]) {
        return encoding_rs::UTF_8;
    }
    if bytes.starts_with(&[0xFF, 0xFE]) {
        return encoding_rs::UTF_16LE;
    }
    if bytes.starts_with(&[0xFE, 0xFF]) {
        return encoding_rs::UTF_16BE;
    }
    // Strict UTF-8 check first (avoid false positives on short Chinese UTF-8 samples)
    if std::str::from_utf8(bytes).is_ok() {
        return encoding_rs::UTF_8;
    }
    let mut detector = EncodingDetector::new();
    detector.feed(bytes, true);
    let guessed = detector.guess(None, true);
    if guessed == encoding_rs::GBK || guessed == encoding_rs::HZ {
        return encoding_rs::GB18030;
    }
    guessed
}

pub fn index_txt_file(path: &Path, title_hint: Option<&str>, custom_regex: Option<&str>) -> ReaderResult<TxtIndexResult> {
    if !path.exists() {
        return Err(ReaderError::NotFound {
            message: format!("文件不存在: {}", path.display()),
        });
    }
    let file_len = std::fs::metadata(path)?.len();
    let title = title_hint
        .filter(|s| !s.trim().is_empty())
        .map(|s| s.trim().to_string())
        .unwrap_or_else(|| {
            path.file_stem()
                .map(|s| s.to_string_lossy().to_string())
                .unwrap_or_else(|| "未命名书籍".into())
        });

    let encoding = detect_encoding_from_file(path)?;
    let bytes = std::fs::read(path)?;
    let (decoded, _, _) = encoding.decode(&bytes);
    let bom_skip = if bytes.starts_with(&[0xEF, 0xBB, 0xBF]) {
        3
    } else if bytes.starts_with(&[0xFF, 0xFE]) || bytes.starts_with(&[0xFE, 0xFF]) {
        2
    } else {
        0
    };

    // To keep exact byte offsets even for multi-byte non-UTF-8 encodings, scan line by line in raw bytes.
    let re = build_chapter_regex(custom_regex)?;
    let mut chapters = Vec::new();
    let mut offset: u64 = bom_skip as u64;
    let total = bytes.len() as u64;

    if encoding == encoding_rs::UTF_16LE || encoding == encoding_rs::UTF_16BE {
        // For UTF-16, align line scanning on 2-byte code units.
        let mut cursor = bom_skip;
        let is_le = encoding == encoding_rs::UTF_16LE;
        while cursor < bytes.len() {
            let line_start = cursor;
            while cursor + 1 < bytes.len() {
                let code = if is_le {
                    u16::from_le_bytes([bytes[cursor], bytes[cursor + 1]])
                } else {
                    u16::from_be_bytes([bytes[cursor], bytes[cursor + 1]])
                };
                cursor += 2;
                if code == 0x000A {
                    break;
                }
            }
            let (line_text, _, _) = encoding.decode(&bytes[line_start..cursor]);
            let trimmed = line_text.trim();
            if is_chapter_heading(trimmed, &re) {
                chapters.push(TxtChapterSlice {
                    index: chapters.len() as u32,
                    title: trimmed.chars().take(60).collect(),
                    byte_start: line_start as u64,
                    byte_end: total,
                });
            }
        }
    } else {
        // UTF-8 / GB18030 / Big5 / ASCII all use single byte 0x0A as LF delimiter.
        let mut start = bom_skip;
        while start < bytes.len() {
            let rel_nl = bytes[start..].iter().position(|&b| b == b'\n');
            let end = match rel_nl {
                Some(pos) => start + pos + 1,
                None => bytes.len(),
            };
            let line_slice = &bytes[start..end];
            // Quick optimization: skip very long lines (cannot be chapter headings).
            if line_slice.len() <= 240 {
                let (line_text, _, _) = encoding.decode(line_slice);
                let trimmed = line_text.trim();
                if is_chapter_heading(trimmed, &re) {
                    chapters.push(TxtChapterSlice {
                        index: chapters.len() as u32,
                        title: trimmed.chars().take(60).collect(),
                        byte_start: start as u64,
                        byte_end: total,
                    });
                }
            }
            start = end;
        }
    }

    // Backfill byte_end ranges and keep preface if substantial.
    if !chapters.is_empty() {
        if chapters[0].byte_start > offset {
            let preface_slice = &bytes[offset as usize..chapters[0].byte_start as usize];
            let (preface_text, _, _) = encoding.decode(preface_slice);
            if preface_text.trim().chars().count() >= 10 {
                chapters.insert(
                    0,
                    TxtChapterSlice {
                        index: 0,
                        title: "序 / 前言".into(),
                        byte_start: offset,
                        byte_end: chapters[0].byte_start,
                    },
                );
            }
        }
        for i in 0..chapters.len() {
            chapters[i].index = i as u32;
            chapters[i].byte_end = if i + 1 < chapters.len() {
                chapters[i + 1].byte_start
            } else {
                total
            };
        }
    } else {
        // Fallback: split by approximate byte chunks on newline boundaries.
        let mut cur = offset;
        let mut idx = 0u32;
        if total <= offset {
            chapters.push(TxtChapterSlice {
                index: 0,
                title: "正文".into(),
                byte_start: 0,
                byte_end: total,
            });
        } else {
            while cur < total {
                let mut target_end = (cur + FALLBACK_CHUNK_BYTES).min(total);
                if target_end < total && encoding != encoding_rs::UTF_16LE && encoding != encoding_rs::UTF_16BE {
                    if let Some(pos) = bytes[target_end as usize..].iter().position(|&b| b == b'\n') {
                        target_end = (target_end as usize + pos + 1) as u64;
                    } else {
                        target_end = total;
                    }
                } else if target_end < total {
                    // Align even boundary for UTF-16
                    if (target_end - cur) % 2 != 0 {
                        target_end = (target_end + 1).min(total);
                    }
                }
                idx += 1;
                chapters.push(TxtChapterSlice {
                    index: idx - 1,
                    title: format!("第 {idx} 节"),
                    byte_start: cur,
                    byte_end: target_end,
                });
                cur = target_end;
            }
        }
    }

    // Touch decoded len check to avoid unused warning
    let _ = decoded.len();

    Ok(TxtIndexResult {
        title,
        encoding_label: encoding.name().to_string(),
        chapters,
        total_bytes: file_len,
    })
}

pub fn read_txt_chapter_blocks(
    path: &Path,
    encoding_label: &str,
    byte_start: u64,
    byte_end: u64,
    chapter_title: &str,
) -> ReaderResult<Vec<ChapterBlock>> {
    if !path.exists() {
        return Err(ReaderError::NotFound {
            message: format!("文件不存在: {}", path.display()),
        });
    }
    let encoding = Encoding::for_label(encoding_label.as_bytes()).unwrap_or(encoding_rs::UTF_8);
    let mut file = File::open(path)?;
    let len = byte_end.saturating_sub(byte_start) as usize;
    let mut buf = vec![0u8; len];
    file.seek(SeekFrom::Start(byte_start))?;
    file.read_exact(&mut buf)?;

    let (text, _, _) = encoding.decode(&buf);
    let mut blocks = Vec::new();
    let lines: Vec<&str> = text.lines().collect();

    let mut first_non_empty_consumed = false;
    blocks.push(ChapterBlock {
        kind: ChapterBlockKind::Heading,
        level: 1,
        text: chapter_title.to_string(),
        image_href: None,
        anchor_id: None,
    });

    for line in lines {
        let trimmed = line.trim();
        if trimmed.is_empty() {
            continue;
        }
        if !first_non_empty_consumed {
            first_non_empty_consumed = true;
            if trimmed == chapter_title.trim() {
                continue;
            }
        }
        blocks.push(ChapterBlock {
            kind: ChapterBlockKind::Paragraph,
            level: 0,
            text: trimmed.to_string(),
            image_href: None,
            anchor_id: None,
        });
    }

    Ok(blocks)
}

fn build_chapter_regex(custom: Option<&str>) -> ReaderResult<Regex> {
    if let Some(pat) = custom.filter(|s| !s.trim().is_empty()) {
        return Ok(Regex::new(pat)?);
    }
    Ok(Regex::new(
        r"^(?:正文\s*)?(?:第[零一二三四五六七八九十百千万两〇0-9]+[章节回卷集部篇话](?:[\s　:：·\-].*)?|(?:楔子|序章|序言|前言|引言|尾声|后记|番外|附录)(?:[\s　:：·\-].*)?|(?:Chapter|CHAPTER|Part|PART|Volume|VOLUME)\s+[0-9IVXLC]+(?:[\s:：\-].*)?)$",
    )?)
}

fn is_chapter_heading(trimmed: &str, re: &Regex) -> bool {
    if trimmed.is_empty() {
        return false;
    }
    let char_count = trimmed.chars().count();
    if char_count > 64 {
        return false;
    }
    re.is_match(trimmed)
}
