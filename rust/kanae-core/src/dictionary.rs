//! 組み込みの小さな辞書。試験と、Mozc を読めなかったときの代わりに使う。学習はしない。

use serde::Deserialize;

use crate::converter::{CandidateKind, Converter, ConverterKind, Entry, Segment, UserWord};

const MAX_PREDICTIONS: usize = 8;

const BUILTIN: &str = include_str!("../data/dictionary.json");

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
    entries: Vec<Word>,
}

#[derive(Deserialize)]
struct Word {
    reading: String,
    surfaces: Vec<String>,
    /// 自分で登録したもの
    #[serde(skip)]
    is_user: bool,
}

/// 読みの順に並べ、二分探索で完全一致と前方一致を引く
pub(crate) struct Dictionary {
    entries: Vec<Word>,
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

    /// 辞書にある語とない部分に、前から順に分ける
    fn split<'a>(&'a self, mut rest: &'a str) -> Vec<&'a str> {
        let mut out = Vec::new();
        let mut unknown = "";
        let whole = rest;
        while let Some(c) = rest.chars().next() {
            let known = if self.exact(rest).next().is_some() {
                Some("")
            } else {
                self.longest_prefix(rest).map(|(_, tail)| tail)
            };
            if let Some(tail) = known {
                if !unknown.is_empty() {
                    out.push(unknown);
                    unknown = "";
                }
                out.push(&rest[..rest.len() - tail.len()]);
                rest = tail;
            } else {
                let from = whole.len() - rest.len() - unknown.len();
                rest = &rest[c.len_utf8()..];
                unknown = &whole[from..whole.len() - rest.len()];
            }
        }
        if !unknown.is_empty() {
            out.push(unknown);
        }
        out
    }

    fn starting_with<'a>(&'a self, prefix: &str) -> impl Iterator<Item = &'a Word> {
        let from = self
            .entries
            .partition_point(|e| e.reading.as_str() < prefix);
        let prefix = prefix.to_string();
        self.entries[from..]
            .iter()
            .take_while(move |e| e.reading.starts_with(&prefix))
    }
}

impl Converter for Dictionary {
    fn kind(&self) -> ConverterKind {
        ConverterKind::Builtin
    }

    fn convert(&mut self, reading: &str, sizes: &[u8]) -> Option<Vec<Segment>> {
        let mut rest = reading;
        let mut parts = Vec::new();
        for &size in sizes {
            let end = rest
                .char_indices()
                .nth(size.into())
                .map_or(rest.len(), |(i, _)| i);
            parts.push(&rest[..end]);
            rest = &rest[end..];
        }
        parts.extend(self.split(rest));
        let segment = |part: &str| Segment {
            reading: part.to_string(),
            entries: numbered(
                self.exact(part)
                    .map(|s| (s.to_string(), CandidateKind::Dictionary))
                    .chain([
                        (part.to_string(), CandidateKind::Hiragana),
                        (to_katakana(part), CandidateKind::Katakana),
                    ]),
            ),
        };
        (!parts.is_empty()).then(|| parts.into_iter().map(segment).collect())
    }

    fn predict(&mut self, reading: &str) -> Vec<Entry> {
        // 1文字では候補が広がりすぎるので、2文字目から予測する
        let predictions = if reading.chars().nth(1).is_some() {
            MAX_PREDICTIONS
        } else {
            0
        };
        let joined = self
            .longest_prefix(reading)
            .map(|(surface, rest)| format!("{surface}{rest}"));
        numbered(
            self.exact(reading)
                .map(str::to_string)
                .chain(joined)
                .map(|s| (s, CandidateKind::Dictionary))
                .chain(
                    self.predictions(reading)
                        .take(predictions)
                        .map(|s| (s.to_string(), CandidateKind::Prediction)),
                ),
        )
    }

    fn commit_conversion(&mut self, _: &[i32]) {}
    fn commit_prediction(&mut self, _: i32) {}
    fn commit_text(&mut self, _: &str, _: &str, _: bool) {}
    fn undo_learning(&mut self) {}
    fn forget(&mut self, _: &str, _: &str) {}
    fn set_words(&mut self, words: &[UserWord]) -> usize {
        self.entries.retain(|e| !e.is_user);
        let word = |w: &UserWord| Word {
            reading: w.reading.clone(),
            surfaces: vec![w.surface.clone()],
            is_user: true,
        };
        self.entries.splice(0..0, words.iter().map(word));
        // 並べ替えても同じ読みの中の順は変わらないので、登録したものが先に来る
        self.entries.sort_by(|a, b| a.reading.cmp(&b.reading));
        words.len()
    }

    fn reading_of(&mut self, text: &str) -> Option<String> {
        let has = |e: &&Word| e.surfaces.iter().any(|s| s == text);
        self.entries.iter().find(has).map(|e| e.reading.clone())
    }

    fn reset_context(&mut self) {}
    fn set_private(&mut self, _: bool) {}
    fn set_loose(&mut self, _: bool) {}
    fn save(&mut self) {}
    fn clear_learning(&mut self) {}
}

fn numbered(items: impl Iterator<Item = (String, CandidateKind)>) -> Vec<Entry> {
    items
        .zip(0..)
        .map(|((surface, kind), id)| Entry {
            id: Some(id),
            ..Entry::own(surface, kind)
        })
        .collect()
}

pub(crate) fn to_katakana(kana: &str) -> String {
    kana.chars()
        .map(|c| match c {
            'ぁ'..='ゖ' => char::from_u32(c as u32 + 0x60).unwrap_or(c),
            _ => c,
        })
        .collect()
}
