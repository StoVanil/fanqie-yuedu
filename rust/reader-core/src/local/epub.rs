use std::collections::HashMap;
use std::fs::File;
use std::io::Read;
use std::path::Path;

use quick_xml::events::{BytesStart, Event};
use quick_xml::Reader;
use zip::ZipArchive;

use crate::error::{ReaderError, ReaderResult};
use crate::model::{ChapterBlock, ChapterBlockKind};

#[derive(Debug, Clone)]
pub struct EpubChapterMeta {
    pub index: u32,
    pub chapter_id: String,
    pub title: String,
    pub href: String,
}

#[derive(Debug, Clone)]
pub struct EpubMetaResult {
    pub title: String,
    pub author: String,
    pub intro: String,
    pub language: Option<String>,
    pub cover_href: Option<String>,
    pub cover_bytes: Option<(String, Vec<u8>)>,
    pub chapters: Vec<EpubChapterMeta>,
}

pub fn parse_epub_metadata(path: &Path) -> ReaderResult<EpubMetaResult> {
    let file = File::open(path)?;
    let mut archive = ZipArchive::new(file)?;

    let container_xml = read_zip_string(&mut archive, "META-INF/container.xml")?;
    let opf_path = parse_container_rootfile(&container_xml)
        .ok_or_else(|| ReaderError::Parse {
            message: "EPUB container.xml 缺少 rootfile".into(),
        })?;
    let opf_dir = parent_dir(&opf_path);
    let opf_xml = read_zip_string(&mut archive, &opf_path)?;
    let opf = parse_opf(&opf_xml, &opf_dir)?;

    let mut title_by_href: HashMap<String, String> = HashMap::new();
    if let Some(nav_href) = &opf.nav_href {
        if let Ok(nav_xml) = read_zip_string(&mut archive, nav_href) {
            let nav_dir = parent_dir(nav_href);
            for (h, t) in parse_nav_toc(&nav_xml, &nav_dir) {
                title_by_href.entry(strip_fragment(&h)).or_insert(t);
            }
        }
    }
    if title_by_href.is_empty() {
        if let Some(ncx_href) = &opf.ncx_href {
            if let Ok(ncx_xml) = read_zip_string(&mut archive, ncx_href) {
                let ncx_dir = parent_dir(ncx_href);
                for (h, t) in parse_ncx_toc(&ncx_xml, &ncx_dir) {
                    title_by_href.entry(strip_fragment(&h)).or_insert(t);
                }
            }
        }
    }

    let cover_bytes = opf.cover_href.as_ref().and_then(|href| {
        let data = read_zip_bytes(&mut archive, href).ok()?;
        let ext = Path::new(href)
            .extension()
            .and_then(|e| e.to_str())
            .unwrap_or("jpg")
            .to_lowercase();
        Some((ext, data))
    });

    let mut chapters = Vec::new();
    for (idx, item_id) in opf.spine_ids.iter().enumerate() {
        if let Some(item) = opf.manifest.get(item_id) {
            let title = title_by_href
                .get(&strip_fragment(&item.href))
                .cloned()
                .unwrap_or_else(|| format!("第 {} 章", idx + 1));
            chapters.push(EpubChapterMeta {
                index: idx as u32,
                chapter_id: item.href.clone(),
                title,
                href: item.href.clone(),
            });
        }
    }

    if chapters.is_empty() {
        return Err(ReaderError::Parse {
            message: "EPUB 中未找到有效章节 (spine 为空)".into(),
        });
    }

    let title = if opf.title.trim().is_empty() {
        path.file_stem()
            .map(|s| s.to_string_lossy().to_string())
            .unwrap_or_else(|| "未命名 EPUB".into())
    } else {
        opf.title
    };

    Ok(EpubMetaResult {
        title,
        author: opf.author,
        intro: opf.description,
        language: opf.language,
        cover_href: opf.cover_href,
        cover_bytes,
        chapters,
    })
}

pub fn read_epub_chapter_blocks(
    path: &Path,
    chapter_href: &str,
    fallback_title: &str,
) -> ReaderResult<Vec<ChapterBlock>> {
    let file = File::open(path)?;
    let mut archive = ZipArchive::new(file)?;
    let xhtml = read_zip_string(&mut archive, chapter_href)?;
    let chapter_dir = parent_dir(chapter_href);
    let mut blocks = parse_xhtml_to_blocks(&xhtml, &chapter_dir);

    if blocks.is_empty() {
        blocks.push(ChapterBlock {
            kind: ChapterBlockKind::Heading,
            level: 1,
            text: fallback_title.to_string(),
            image_href: None,
            anchor_id: None,
        });
    } else if !matches!(blocks[0].kind, ChapterBlockKind::Heading) && !fallback_title.trim().is_empty() {
        blocks.insert(
            0,
            ChapterBlock {
                kind: ChapterBlockKind::Heading,
                level: 1,
                text: fallback_title.to_string(),
                image_href: None,
                anchor_id: None,
            },
        );
    }

    Ok(blocks)
}

pub fn read_epub_resource_bytes(path: &Path, href: &str) -> ReaderResult<Vec<u8>> {
    let file = File::open(path)?;
    let mut archive = ZipArchive::new(file)?;
    read_zip_bytes(&mut archive, href)
}

struct ManifestItem {
    href: String,
    media_type: String,
    properties: String,
}

struct ParsedOpf {
    title: String,
    author: String,
    description: String,
    language: Option<String>,
    manifest: HashMap<String, ManifestItem>,
    spine_ids: Vec<String>,
    cover_href: Option<String>,
    ncx_href: Option<String>,
    nav_href: Option<String>,
}

fn parse_container_rootfile(xml: &str) -> Option<String> {
    let mut reader = Reader::from_str(xml);
    reader.config_mut().trim_text(true);
    let mut buf = Vec::new();
    loop {
        match reader.read_event_into(&mut buf) {
            Ok(Event::Start(e)) | Ok(Event::Empty(e)) => {
                if local_name(e.name().as_ref()) == "rootfile" {
                    if let Some(p) = attr_value(&e, "full-path") {
                        return Some(normalize_zip_path(&p));
                    }
                }
            }
            Ok(Event::Eof) | Err(_) => break,
            _ => {}
        }
        buf.clear();
    }
    None
}

fn parse_opf(xml: &str, opf_dir: &str) -> ReaderResult<ParsedOpf> {
    let mut reader = Reader::from_str(xml);
    reader.config_mut().trim_text(true);
    let mut buf = Vec::new();

    let mut title = String::new();
    let mut author = String::new();
    let mut description = String::new();
    let mut language = None;
    let mut cover_id: Option<String> = None;
    let mut manifest: HashMap<String, ManifestItem> = HashMap::new();
    let mut spine_ids: Vec<String> = Vec::new();
    let mut ncx_id_from_spine: Option<String> = None;
    let mut current_meta_tag: Option<String> = None;

    loop {
        match reader.read_event_into(&mut buf) {
            Ok(Event::Start(e)) => {
                let lname = local_name(e.name().as_ref()).to_string();
                match lname.as_str() {
                    "title" | "creator" | "description" | "language" => {
                        current_meta_tag = Some(lname);
                    }
                    "meta" => {
                        if attr_value(&e, "name").as_deref() == Some("cover") {
                            cover_id = attr_value(&e, "content");
                        }
                    }
                    "item" => {
                        insert_manifest_item(&e, opf_dir, &mut manifest);
                    }
                    "spine" => {
                        ncx_id_from_spine = attr_value(&e, "toc");
                    }
                    "itemref" => {
                        if let Some(idref) = attr_value(&e, "idref") {
                            spine_ids.push(idref);
                        }
                    }
                    _ => {}
                }
            }
            Ok(Event::Empty(e)) => {
                let qname = e.name();
                let lname = local_name(qname.as_ref());
                match lname {
                    "meta" => {
                        if attr_value(&e, "name").as_deref() == Some("cover") {
                            cover_id = attr_value(&e, "content");
                        }
                    }
                    "item" => insert_manifest_item(&e, opf_dir, &mut manifest),
                    "itemref" => {
                        if let Some(idref) = attr_value(&e, "idref") {
                            spine_ids.push(idref);
                        }
                    }
                    _ => {}
                }
            }
            Ok(Event::Text(t)) => {
                if let Some(tag) = &current_meta_tag {
                    let val = t.unescape().unwrap_or_default().trim().to_string();
                    if !val.is_empty() {
                        match tag.as_str() {
                            "title" if title.is_empty() => title = val,
                            "creator" => {
                                if author.is_empty() {
                                    author = val;
                                } else {
                                    author.push_str(" / ");
                                    author.push_str(&val);
                                }
                            }
                            "description" if description.is_empty() => description = val,
                            "language" if language.is_none() => language = Some(val),
                            _ => {}
                        }
                    }
                }
            }
            Ok(Event::End(e)) => {
                let qname = e.name();
                let lname = local_name(qname.as_ref());
                if current_meta_tag.as_deref() == Some(lname) {
                    current_meta_tag = None;
                }
            }
            Ok(Event::Eof) => break,
            Err(e) => {
                return Err(ReaderError::Parse {
                    message: format!("OPF XML 解析错误: {e}"),
                });
            }
            _ => {}
        }
        buf.clear();
    }

    let cover_href = cover_id
        .and_then(|id| manifest.get(&id).map(|m| m.href.clone()))
        .or_else(|| {
            manifest
                .values()
                .find(|m| m.properties.split_whitespace().any(|p| p == "cover-image"))
                .map(|m| m.href.clone())
        });

    let nav_href = manifest
        .values()
        .find(|m| m.properties.split_whitespace().any(|p| p == "nav"))
        .map(|m| m.href.clone());

    let ncx_href = ncx_id_from_spine
        .and_then(|id| manifest.get(&id).map(|m| m.href.clone()))
        .or_else(|| {
            manifest
                .values()
                .find(|m| m.media_type == "application/x-dtbncx+xml")
                .map(|m| m.href.clone())
        });

    Ok(ParsedOpf {
        title,
        author,
        description,
        language,
        manifest,
        spine_ids,
        cover_href,
        ncx_href,
        nav_href,
    })
}

fn insert_manifest_item(e: &BytesStart<'_>, opf_dir: &str, manifest: &mut HashMap<String, ManifestItem>) {
    if let (Some(id), Some(href)) = (attr_value(e, "id"), attr_value(e, "href")) {
        let resolved = resolve_zip_path(opf_dir, &href);
        let media_type = attr_value(e, "media-type").unwrap_or_default();
        let properties = attr_value(e, "properties").unwrap_or_default();
        manifest.insert(
            id,
            ManifestItem {
                href: resolved,
                media_type,
                properties,
            },
        );
    }
}

fn parse_ncx_toc(xml: &str, ncx_dir: &str) -> Vec<(String, String)> {
    let mut reader = Reader::from_str(xml);
    reader.config_mut().trim_text(true);
    let mut buf = Vec::new();
    let mut out = Vec::new();
    let mut in_text = false;
    let mut cur_label = String::new();
    let mut cur_src: Option<String> = None;

    loop {
        match reader.read_event_into(&mut buf) {
            Ok(Event::Start(e)) => match local_name(e.name().as_ref()) {
                "navPoint" => {
                    cur_label.clear();
                    cur_src = None;
                }
                "text" => in_text = true,
                "content" => {
                    if let Some(src) = attr_value(&e, "src") {
                        cur_src = Some(resolve_zip_path(ncx_dir, &src));
                    }
                }
                _ => {}
            },
            Ok(Event::Empty(e)) => {
                if local_name(e.name().as_ref()) == "content" {
                    if let Some(src) = attr_value(&e, "src") {
                        cur_src = Some(resolve_zip_path(ncx_dir, &src));
                    }
                }
            }
            Ok(Event::Text(t)) => {
                if in_text {
                    let s = t.unescape().unwrap_or_default();
                    cur_label.push_str(&s);
                }
            }
            Ok(Event::End(e)) => match local_name(e.name().as_ref()) {
                "text" => in_text = false,
                "navPoint" => {
                    let label = cur_label.trim().to_string();
                    if let Some(src) = cur_src.take() {
                        if !label.is_empty() {
                            out.push((src, label));
                        }
                    }
                }
                _ => {}
            },
            Ok(Event::Eof) | Err(_) => break,
            _ => {}
        }
        buf.clear();
    }
    out
}

fn parse_nav_toc(xml: &str, nav_dir: &str) -> Vec<(String, String)> {
    let mut reader = Reader::from_str(xml);
    reader.config_mut().trim_text(true);
    let mut buf = Vec::new();
    let mut out = Vec::new();
    let mut in_link = false;
    let mut cur_href: Option<String> = None;
    let mut cur_text = String::new();

    loop {
        match reader.read_event_into(&mut buf) {
            Ok(Event::Start(e)) => {
                if local_name(e.name().as_ref()) == "a" {
                    if let Some(href) = attr_value(&e, "href") {
                        in_link = true;
                        cur_href = Some(resolve_zip_path(nav_dir, &href));
                        cur_text.clear();
                    }
                }
            }
            Ok(Event::Text(t)) => {
                if in_link {
                    cur_text.push_str(&t.unescape().unwrap_or_default());
                }
            }
            Ok(Event::End(e)) => {
                if local_name(e.name().as_ref()) == "a" && in_link {
                    in_link = false;
                    let label = cur_text.trim().to_string();
                    if let Some(href) = cur_href.take() {
                        if !label.is_empty() {
                            out.push((href, label));
                        }
                    }
                }
            }
            Ok(Event::Eof) | Err(_) => break,
            _ => {}
        }
        buf.clear();
    }
    out
}

fn parse_xhtml_to_blocks(xhtml: &str, chapter_dir: &str) -> Vec<ChapterBlock> {
    let mut reader = Reader::from_str(xhtml);
    reader.config_mut().trim_text(false);
    let mut buf = Vec::new();

    let mut blocks = Vec::new();
    let mut in_body = false;
    let mut skip_depth = 0usize;
    let mut cur_kind: Option<ChapterBlockKind> = None;
    let mut cur_level: u32 = 0;
    let mut cur_text = String::new();
    let mut cur_anchor: Option<String> = None;

    let flush_block = |blocks: &mut Vec<ChapterBlock>,
                       kind: &mut Option<ChapterBlockKind>,
                       level: &mut u32,
                       text: &mut String,
                       anchor: &mut Option<String>| {
        if let Some(k) = kind.take() {
            let normalized = collapse_whitespace(text);
            if !normalized.is_empty() {
                blocks.push(ChapterBlock {
                    kind: k,
                    level: *level,
                    text: normalized,
                    image_href: None,
                    anchor_id: anchor.take(),
                });
            }
        }
        *level = 0;
        text.clear();
        *anchor = None;
    };

    loop {
        match reader.read_event_into(&mut buf) {
            Ok(Event::Start(e)) => {
                let qname = e.name();
                let tag = local_name(qname.as_ref());
                if tag == "body" {
                    in_body = true;
                } else if in_body {
                    if matches!(tag, "script" | "style" | "head" | "svg") {
                        skip_depth += 1;
                    } else if skip_depth == 0 {
                        match tag {
                            "h1" | "h2" | "h3" | "h4" | "h5" | "h6" => {
                                flush_block(&mut blocks, &mut cur_kind, &mut cur_level, &mut cur_text, &mut cur_anchor);
                                cur_kind = Some(ChapterBlockKind::Heading);
                                cur_level = tag[1..].parse::<u32>().unwrap_or(1);
                                cur_anchor = attr_value(&e, "id");
                            }
                            "p" | "li" | "div" => {
                                if cur_kind.is_none() || tag == "p" || tag == "li" {
                                    flush_block(&mut blocks, &mut cur_kind, &mut cur_level, &mut cur_text, &mut cur_anchor);
                                    cur_kind = Some(ChapterBlockKind::Paragraph);
                                    cur_anchor = attr_value(&e, "id");
                                }
                            }
                            "blockquote" => {
                                flush_block(&mut blocks, &mut cur_kind, &mut cur_level, &mut cur_text, &mut cur_anchor);
                                cur_kind = Some(ChapterBlockKind::Quote);
                                cur_anchor = attr_value(&e, "id");
                            }
                            "br" => {
                                if cur_kind.is_some() {
                                    cur_text.push(' ');
                                }
                            }
                            "img" => {
                                flush_block(&mut blocks, &mut cur_kind, &mut cur_level, &mut cur_text, &mut cur_anchor);
                                if let Some(src) = attr_value(&e, "src") {
                                    let resolved = resolve_zip_path(chapter_dir, &src);
                                    let alt = attr_value(&e, "alt").unwrap_or_default();
                                    blocks.push(ChapterBlock {
                                        kind: ChapterBlockKind::Image,
                                        level: 0,
                                        text: alt.trim().to_string(),
                                        image_href: Some(resolved),
                                        anchor_id: attr_value(&e, "id"),
                                    });
                                }
                            }
                            _ => {
                                if cur_anchor.is_none() {
                                    cur_anchor = attr_value(&e, "id");
                                }
                            }
                        }
                    }
                }
            }
            Ok(Event::Empty(e)) => {
                if in_body && skip_depth == 0 {
                    let qname = e.name();
                    let tag = local_name(qname.as_ref());
                    if tag == "br" && cur_kind.is_some() {
                        cur_text.push(' ');
                    } else if tag == "img" {
                        flush_block(&mut blocks, &mut cur_kind, &mut cur_level, &mut cur_text, &mut cur_anchor);
                        if let Some(src) = attr_value(&e, "src") {
                            let resolved = resolve_zip_path(chapter_dir, &src);
                            let alt = attr_value(&e, "alt").unwrap_or_default();
                            blocks.push(ChapterBlock {
                                kind: ChapterBlockKind::Image,
                                level: 0,
                                text: alt.trim().to_string(),
                                image_href: Some(resolved),
                                anchor_id: attr_value(&e, "id"),
                            });
                        }
                    }
                }
            }
            Ok(Event::Text(t)) => {
                if in_body && skip_depth == 0 {
                    let s = t.unescape().unwrap_or_default();
                    if cur_kind.is_none() && !s.trim().is_empty() {
                        cur_kind = Some(ChapterBlockKind::Paragraph);
                    }
                    if cur_kind.is_some() {
                        cur_text.push_str(&s);
                    }
                }
            }
            Ok(Event::End(e)) => {
                let qname = e.name();
                let tag = local_name(qname.as_ref());
                if tag == "body" {
                    flush_block(&mut blocks, &mut cur_kind, &mut cur_level, &mut cur_text, &mut cur_anchor);
                    in_body = false;
                } else if skip_depth > 0 && matches!(tag, "script" | "style" | "head" | "svg") {
                    skip_depth -= 1;
                } else if in_body && skip_depth == 0 {
                    if matches!(tag, "h1" | "h2" | "h3" | "h4" | "h5" | "h6" | "p" | "li" | "blockquote" | "div") {
                        flush_block(&mut blocks, &mut cur_kind, &mut cur_level, &mut cur_text, &mut cur_anchor);
                    }
                }
            }
            Ok(Event::Eof) | Err(_) => break,
            _ => {}
        }
        buf.clear();
    }

    flush_block(&mut blocks, &mut cur_kind, &mut cur_level, &mut cur_text, &mut cur_anchor);
    blocks
}

fn collapse_whitespace(raw: &str) -> String {
    let mut out = String::with_capacity(raw.len());
    let mut prev_space = false;
    for ch in raw.chars() {
        if ch.is_whitespace() && ch != '\u{3000}' {
            if !prev_space && !out.is_empty() {
                out.push(' ');
                prev_space = true;
            }
        } else {
            out.push(ch);
            prev_space = false;
        }
    }
    out.trim().to_string()
}

fn read_zip_string(archive: &mut ZipArchive<File>, path: &str) -> ReaderResult<String> {
    let bytes = read_zip_bytes(archive, path)?;
    Ok(String::from_utf8_lossy(&bytes).into_owned())
}

fn read_zip_bytes(archive: &mut ZipArchive<File>, path: &str) -> ReaderResult<Vec<u8>> {
    let normalized = normalize_zip_path(&strip_fragment(path));
    if let Ok(mut entry) = archive.by_name(&normalized) {
        let mut buf = Vec::new();
        entry.read_to_end(&mut buf)?;
        return Ok(buf);
    }
    // Case-insensitive / percent-decoded fallback
    let target_lower = percent_decode(&normalized).to_lowercase();
    for i in 0..archive.len() {
        let mut entry = archive.by_index(i)?;
        if normalize_zip_path(entry.name()).to_lowercase() == target_lower {
            let mut buf = Vec::new();
            entry.read_to_end(&mut buf)?;
            return Ok(buf);
        }
    }
    Err(ReaderError::NotFound {
        message: format!("EPUB 内未找到条目: {normalized}"),
    })
}

fn local_name(name: &[u8]) -> &str {
    let s = std::str::from_utf8(name).unwrap_or("");
    s.rsplit(':').next().unwrap_or(s)
}

fn attr_value(e: &BytesStart<'_>, target: &str) -> Option<String> {
    for attr in e.attributes().flatten() {
        if local_name(attr.key.as_ref()) == target {
            if let Ok(val) = attr.unescape_value() {
                return Some(val.into_owned());
            }
        }
    }
    None
}

fn parent_dir(path: &str) -> String {
    let norm = normalize_zip_path(path);
    match norm.rfind('/') {
        Some(idx) => norm[..idx].to_string(),
        None => String::new(),
    }
}

fn resolve_zip_path(base_dir: &str, href: &str) -> String {
    let clean = strip_fragment(href);
    let combined = if base_dir.is_empty() || clean.starts_with('/') {
        clean
    } else {
        format!("{base_dir}/{clean}")
    };
    normalize_zip_path(&combined)
}

fn strip_fragment(href: &str) -> String {
    href.split('#').next().unwrap_or(href).to_string()
}

fn normalize_zip_path(path: &str) -> String {
    let replaced = path.replace('\\', "/");
    let mut parts: Vec<&str> = Vec::new();
    for seg in replaced.split('/') {
        match seg {
            "" | "." => {}
            ".." => {
                parts.pop();
            }
            s => parts.push(s),
        }
    }
    parts.join("/")
}

fn percent_decode(s: &str) -> String {
    let mut out = Vec::with_capacity(s.len());
    let bytes = s.as_bytes();
    let mut i = 0;
    while i < bytes.len() {
        if bytes[i] == b'%' && i + 2 < bytes.len() {
            if let (Some(h), Some(l)) = (hex_val(bytes[i + 1]), hex_val(bytes[i + 2])) {
                out.push((h << 4) | l);
                i += 3;
                continue;
            }
        }
        out.push(bytes[i]);
        i += 1;
    }
    String::from_utf8_lossy(&out).into_owned()
}

fn hex_val(b: u8) -> Option<u8> {
    match b {
        b'0'..=b'9' => Some(b - b'0'),
        b'a'..=b'f' => Some(b - b'a' + 10),
        b'A'..=b'F' => Some(b - b'A' + 10),
        _ => None,
    }
}
