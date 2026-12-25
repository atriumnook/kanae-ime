//! 変換エンジンの候補に足すもの: 英字表記の語と「もしかして」。

use crate::converter::{CandidateKind, Entry};
use crate::dictionary::Dictionary;

const CORRECTIONS: &str = include_str!("../data/corrections.tsv");

pub(crate) struct Supplement {
    words: Dictionary,
    corrections: Vec<(&'static str, &'static str)>,
}

impl Supplement {
    pub fn builtin() -> Self {
        Self {
            words: Dictionary::builtin(),
            corrections: CORRECTIONS
                .lines()
                .filter(|line| !line.starts_with('#'))
                .filter_map(|line| line.split_once('\t'))
                .collect(),
        }
    }

    /// 読み全体に当てはまるものを加える。英字表記は先頭、「もしかして」は1番目の候補の次に置く
    pub fn add(&self, reading: &str, entries: &mut Vec<Entry>) {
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
            entries.retain(|e| e.surface != *right);
            entries.insert(
                entries.len().min(1),
                entry(right, CandidateKind::Correction),
            );
        }
        let english = |s: &&str| s.contains(|c: char| c.is_ascii_alphabetic());
        for word in self.words.exact(reading).filter(english) {
            entries.retain(|e| e.surface != word);
            entries.insert(0, entry(word, CandidateKind::Dictionary));
        }
    }
}

fn entry(surface: &str, kind: CandidateKind) -> Entry {
    Entry {
        id: None,
        surface: surface.to_string(),
        kind,
    }
}
