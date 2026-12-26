use regex::Regex;

use crate::error::ReaderResult;
use crate::model::{ChapterBlock, ReplaceRuleItem};

pub fn apply_rules_to_text(input: &str, rules: &[ReplaceRuleItem], book_id: &str) -> String {
    if rules.is_empty() || input.is_empty() {
        return input.to_string();
    }
    let mut current = input.to_string();
    for rule in rules {
        if !rule.enabled || rule.pattern.is_empty() {
            continue;
        }
        if let Some(target_book) = &rule.book_id {
            if !target_book.is_empty() && target_book != book_id {
                continue;
            }
        }
        if rule.is_regex {
            if let Ok(re) = Regex::new(&rule.pattern) {
                current = re.replace_all(&current, rule.replacement.as_str()).into_owned();
            }
        } else {
            current = current.replace(&rule.pattern, &rule.replacement);
        }
    }
    current
}

pub fn apply_rules_to_blocks(
    blocks: &mut [ChapterBlock],
    rules: &[ReplaceRuleItem],
    book_id: &str,
) {
    if rules.is_empty() {
        return;
    }
    for block in blocks.iter_mut() {
        if !block.text.is_empty() {
            block.text = apply_rules_to_text(&block.text, rules, book_id);
        }
    }
}

pub fn validate_rule(pattern: &str, is_regex: bool) -> ReaderResult<()> {
    if pattern.is_empty() {
        return Err(crate::error::ReaderError::InvalidInput {
            message: "匹配规则不能为空".into(),
        });
    }
    if is_regex {
        let _ = Regex::new(pattern)?;
    }
    Ok(())
}
