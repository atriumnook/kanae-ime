//! 自分で足すローマ字の規則と、英字の並びの読み書き。

use serde::{Deserialize, Serialize};

use crate::romaji::RomajiRule;

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum TableError {
    Invalid { line: u32 },
}

impl std::fmt::Display for TableError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        match self {
            Self::Invalid { line: 0 } => f.write_str("表を読めません"),
            Self::Invalid { line } => write!(f, "{line}行目を読めません"),
        }
    }
}
impl std::error::Error for TableError {}

const BROKEN: TableError = TableError::Invalid { line: 0 };

#[derive(Serialize, Deserialize)]
struct RomajiFile {
    rules: Vec<RuleEntry>,
}

#[derive(Serialize, Deserialize)]
struct RuleEntry {
    keys: String,
    #[serde(default)]
    kana: String,
    #[serde(default, skip_serializing_if = "String::is_empty")]
    rest: String,
}

pub fn parse_romaji_rules(text: String) -> Result<Vec<RomajiRule>, TableError> {
    let text = text.trim_start_matches('\u{FEFF}');
    if text.trim_start().starts_with('{') {
        let file: RomajiFile = serde_json::from_str(text).map_err(|_| BROKEN)?;
        let rule = |e: RuleEntry| rule(&e.keys, &e.kana, &e.rest).ok_or(BROKEN);
        return file.rules.into_iter().map(rule).collect();
    }
    text.lines()
        .zip(1..)
        .filter(|(l, _)| !l.trim().is_empty() && !l.starts_with("# ") && *l != "#")
        .map(|(l, line)| {
            let mut fields = l.split('\t').map(str::trim);
            let mut next = || fields.next().unwrap_or_default();
            rule(next(), next(), next()).ok_or(TableError::Invalid { line })
        })
        .collect()
}

fn rule(keys: &str, kana: &str, rest: &str) -> Option<RomajiRule> {
    let is_typed = |s: &str| s.chars().all(|c| c.is_ascii_graphic());
    let is_good = !keys.is_empty()
        && is_typed(keys)
        && is_typed(rest)
        && rest.len() < keys.len()
        && !kana.contains(char::is_control);
    is_good.then(|| RomajiRule {
        keys: keys.to_ascii_lowercase(),
        kana: kana.to_string(),
        rest: rest.to_ascii_lowercase(),
    })
}

pub fn romaji_rules_to_json(rules: Vec<RomajiRule>) -> String {
    let entry = |r: RomajiRule| RuleEntry {
        keys: r.keys,
        kana: r.kana,
        rest: r.rest,
    };
    to_json(&RomajiFile {
        rules: rules.into_iter().map(entry).collect(),
    })
}

/// QWERTY の「qwertyuiop」「asdfghjkl;」「zxcvbnm,./」の位置に置く文字
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct LetterLayout {
    pub name: String,
    pub rows: Vec<String>,
}

/// 英字が1つでも欠けていれば打てなくなるので、a から z までがちょうど1つずつあるものだけを読む
pub fn parse_letter_layout(json: String) -> Result<LetterLayout, TableError> {
    let layout: LetterLayout =
        serde_json::from_str(json.trim_start_matches('\u{FEFF}')).map_err(|_| BROKEN)?;
    let mut keys: Vec<char> = layout.rows.concat().chars().collect();
    let is_whole = layout.rows.len() == 3 && layout.rows.iter().all(|r| r.chars().count() == 10);
    let is_typed = keys.iter().all(char::is_ascii_graphic);
    let letters = keys.iter().filter(|c| c.is_ascii_lowercase()).count();
    keys.sort_unstable();
    keys.dedup();
    if layout.name.trim().is_empty() || !is_whole || !is_typed || letters != 26 || keys.len() != 30
    {
        return Err(BROKEN);
    }
    Ok(layout)
}

pub fn letter_layout_to_json(layout: LetterLayout) -> String {
    to_json(&layout)
}

fn to_json(value: &impl Serialize) -> String {
    serde_json::to_string_pretty(value).unwrap_or_default()
}
