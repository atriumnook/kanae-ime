//! 変換エンジンの候補に足すもの: 英字表記の語と「もしかして」。

use std::collections::HashMap;

use crate::converter::{CandidateKind, Entry};

const CORRECTIONS: &str = include_str!("../data/corrections.tsv");
const TERMS: &str = include_str!("../data/english_terms.tsv");

pub(crate) struct Supplement {
    terms: HashMap<&'static str, Term>,
    corrections: Vec<(&'static str, &'static str)>,
}

struct Term {
    surface: &'static str,
    /// 商品名など、英字で書くのがふつうのもの
    is_first: bool,
}

impl Supplement {
    pub fn builtin() -> Self {
        Self {
            terms: lines(TERMS)
                .filter_map(|line| {
                    let mut fields = line.split('\t');
                    let (reading, surface) = (fields.next()?, fields.next()?);
                    let is_first = fields.next().is_none();
                    Some((reading, Term { surface, is_first }))
                })
                .collect(),
            corrections: lines(CORRECTIONS)
                .filter_map(|line| line.split_once('\t'))
                .collect(),
        }
    }

    /// 読みに当てはまるものを加える。「もしかして」は1番目の候補の次に、商品名などは先頭に置く。
    /// 長い文の一部(`is_whole` が偽)では、エンジンが前後から選んだ1番目を残す
    pub fn add(&self, reading: &str, is_whole: bool, entries: &mut Vec<Entry>) {
        let corrections = self
            .corrections
            .iter()
            .filter(|(wrong, _)| *wrong == reading);
        for (_, right) in corrections {
            // エンジンが同じ訂正を出していれば、学習に使えるそちらを残す
            if entries
                .iter()
                .any(|e| e.surface == *right && e.kind == CandidateKind::Correction)
            {
                continue;
            }
            insert(entries, 1, right, CandidateKind::Correction);
        }
        if let Some(term) = self.terms.get(reading) {
            // 選んだことのある語は、エンジンが覚えた順のままにする
            if entries
                .iter()
                .any(|e| e.surface == term.surface && e.is_learned)
            {
                return;
            }
            let chosen = entries.first().is_some_and(|e| e.is_learned);
            let at = if term.is_first && is_whole && !chosen {
                0
            } else {
                1
            };
            insert(entries, at, term.surface, CandidateKind::Dictionary);
        }
    }
}

fn lines(text: &'static str) -> impl Iterator<Item = &'static str> {
    text.lines().filter(|line| !line.starts_with('#'))
}

fn insert(entries: &mut Vec<Entry>, at: usize, surface: &str, kind: CandidateKind) {
    entries.retain(|e| e.surface != surface);
    entries.insert(at.min(entries.len()), Entry::own(surface, kind));
}
