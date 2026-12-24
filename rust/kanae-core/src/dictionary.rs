//! 仮のローカル辞書(v0.1)。Phase 2 で Mozc に置き換える。

use serde::Deserialize;

const BUILTIN: &str = include_str!("../data/dictionary.json");

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum CandidateKind {
    Dictionary,
    Prediction,
    Hiragana,
    Katakana,
    Raw,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Candidate {
    pub surface: String,
    pub kind: CandidateKind,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum DictionaryError {
    InvalidJson,
}

impl std::fmt::Display for DictionaryError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str("辞書の JSON を読めません")
    }
}
impl std::error::Error for DictionaryError {}

#[derive(Deserialize)]
struct File {
    entries: Vec<Entry>,
}

#[derive(Deserialize)]
struct Entry {
    reading: String,
    surfaces: Vec<String>,
}

/// 読みの順に並べ、二分探索で完全一致と前方一致を引く
pub(crate) struct Dictionary {
    entries: Vec<Entry>,
}

impl Dictionary {
    pub fn builtin() -> Self {
        Self::from_json(BUILTIN).expect("組み込み辞書が壊れています")
    }

    pub fn from_json(json: &str) -> Result<Self, DictionaryError> {
        let mut entries = serde_json::from_str::<File>(json)
            .map_err(|_| DictionaryError::InvalidJson)?
            .entries;
        entries.sort_by(|a, b| a.reading.cmp(&b.reading));
        Ok(Self { entries })
    }

    pub fn exact<'a>(&'a self, reading: &str) -> impl Iterator<Item = &'a str> {
        self.starting_with(reading)
            .take_while(move |e| e.reading == reading)
            .flat_map(|e| e.surfaces.iter().map(String::as_str))
    }

    /// `reading` より長い読みを持つ語
    pub fn predictions<'a>(&'a self, reading: &str) -> impl Iterator<Item = &'a str> {
        self.starting_with(reading)
            .filter(move |e| e.reading != reading)
            .flat_map(|e| e.surfaces.iter().map(String::as_str))
    }

    /// 前方の最長一致。(先頭の表記, 残りの読み)
    pub fn longest_prefix<'a>(&'a self, reading: &'a str) -> Option<(&'a str, &'a str)> {
        // 1文字の読みは誤爆が多いので、2文字以上で探す
        let min = reading.char_indices().nth(2)?.0;
        let mut cuts = reading
            .char_indices()
            .map(|(i, _)| i)
            .rev()
            .take_while(|&i| i >= min);
        cuts.find_map(|i| {
            self.exact(&reading[..i])
                .next()
                .map(|surface| (surface, &reading[i..]))
        })
    }

    fn starting_with<'a>(&'a self, prefix: &str) -> impl Iterator<Item = &'a Entry> {
        let from = self
            .entries
            .partition_point(|e| e.reading.as_str() < prefix);
        let prefix = prefix.to_string();
        self.entries[from..]
            .iter()
            .take_while(move |e| e.reading.starts_with(&prefix))
    }
}

pub(crate) fn to_katakana(kana: &str) -> String {
    kana.chars()
        .map(|c| match c {
            'ぁ'..='ゖ' => char::from_u32(c as u32 + 0x60).unwrap_or(c),
            _ => c,
        })
        .collect()
}
