use crate::model::{ChapterBlock, ChapterBlockKind, TtsSentence};

/// Splits chapter blocks into TTS sentences using exact UTF-16 code unit offsets
/// that match `join_blocks_plain_text(blocks)` (and therefore Kotlin `String`/`Spannable`).
pub fn split_blocks_to_sentences(blocks: &[ChapterBlock]) -> Vec<TtsSentence> {
    let mut sentences = Vec::new();
    let mut utf16_cursor: u32 = 0;

    for (block_idx, block) in blocks.iter().enumerate() {
        if block_idx > 0 {
            // Single '\n' separator between blocks (1 UTF-16 code unit)
            utf16_cursor += 1;
        }
        let block_utf16_len = block.text.encode_utf16().count() as u32;

        if matches!(block.kind, ChapterBlockKind::Image) || block.text.trim().is_empty() {
            utf16_cursor += block_utf16_len;
            continue;
        }

        let mut seg_start_byte: usize = 0;
        let mut seg_start_u16: u32 = utf16_cursor;
        let mut cur_u16: u32 = utf16_cursor;

        let chars: Vec<(usize, char)> = block.text.char_indices().collect();
        let mut i = 0;
        while i < chars.len() {
            let (byte_pos, ch) = chars[i];
            let ch_u16 = ch.len_utf16() as u32;
            cur_u16 += ch_u16;

            let is_boundary = is_sentence_terminator(ch);
            if is_boundary {
                // Consume trailing closing quotes/brackets or repeated terminators so they stay attached.
                while i + 1 < chars.len() {
                    let next_ch = chars[i + 1].1;
                    if is_sentence_terminator(next_ch) || is_closing_quote(next_ch) {
                        i += 1;
                        cur_u16 += next_ch.len_utf16() as u32;
                    } else {
                        break;
                    }
                }
                let seg_end_byte = if i + 1 < chars.len() {
                    chars[i + 1].0
                } else {
                    block.text.len()
                };
                push_trimmed_sentence(
                    &mut sentences,
                    block_idx as u32,
                    &block.text[seg_start_byte..seg_end_byte],
                    seg_start_u16,
                );
                seg_start_byte = seg_end_byte;
                seg_start_u16 = cur_u16;
            } else if ch == '\n' {
                push_trimmed_sentence(
                    &mut sentences,
                    block_idx as u32,
                    &block.text[seg_start_byte..byte_pos],
                    seg_start_u16,
                );
                seg_start_byte = byte_pos + ch.len_utf8();
                seg_start_u16 = cur_u16;
            }
            i += 1;
        }

        if seg_start_byte < block.text.len() {
            push_trimmed_sentence(
                &mut sentences,
                block_idx as u32,
                &block.text[seg_start_byte..],
                seg_start_u16,
            );
        }

        utf16_cursor += block_utf16_len;
    }

    sentences
}

fn push_trimmed_sentence(
    out: &mut Vec<TtsSentence>,
    block_index: u32,
    raw_slice: &str,
    base_u16: u32,
) {
    let trimmed_start = raw_slice.trim_start();
    let leading_ws_bytes = raw_slice.len() - trimmed_start.len();
    let leading_ws_u16 = raw_slice[..leading_ws_bytes].encode_utf16().count() as u32;

    let trimmed = trimmed_start.trim_end();
    if trimmed.is_empty() {
        return;
    }
    // Skip pure punctuation / divider noise lines for TTS
    if !trimmed.chars().any(|c| c.is_alphanumeric()) {
        return;
    }

    let len_u16 = trimmed.encode_utf16().count() as u32;
    let char_start = base_u16 + leading_ws_u16;
    let char_end = char_start + len_u16;

    out.push(TtsSentence {
        index: out.len() as u32,
        block_index,
        text: trimmed.to_string(),
        char_start,
        char_end,
    });
}

fn is_sentence_terminator(c: char) -> bool {
    matches!(c, '。' | '！' | '？' | '；' | '…' | '!' | '?' | ';')
}

fn is_closing_quote(c: char) -> bool {
    matches!(
        c,
        '”' | '’' | '」' | '』' | '》' | '）' | '】' | '"' | '\'' | ')' | ']'
    )
}
