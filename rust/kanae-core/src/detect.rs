//! 簡易な日英判定。規則と語の一覧だけで決める(v0.1)。

use std::collections::HashSet;
use std::sync::OnceLock;

use crate::romaji::parse;

/// ローマ字としても読めてしまうが、英語として打つことが多い語
const ENGLISH_WORDS: &str = include_str!("../data/english_words.txt");

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum LanguageGuess {
    Japanese,
    English,
    Undecided,
}

fn english_words() -> &'static HashSet<&'static str> {
    static W: OnceLock<HashSet<&'static str>> = OnceLock::new();
    W.get_or_init(|| {
        ENGLISH_WORDS
            .lines()
            .filter(|l| !l.starts_with('#'))
            .flat_map(str::split_whitespace)
            .collect()
    })
}

pub fn detect_language(input: String) -> LanguageGuess {
    guess(&input)
}

pub(crate) fn guess(input: &str) -> LanguageGuess {
    if !input.chars().any(|c| c.is_ascii_alphabetic()) {
        return LanguageGuess::Undecided;
    }
    let looks_like_identifier = input.contains(['_', '/', '@', '+', '#', '\\']);
    if input.starts_with(|c: char| c.is_ascii_uppercase())
        || looks_like_identifier
        || english_words().contains(input.to_ascii_lowercase().as_str())
    {
        return LanguageGuess::English;
    }
    let parsed = parse(input);
    if parsed.unreadable {
        LanguageGuess::English
    } else if parsed.kana.is_empty() {
        LanguageGuess::Undecided
    } else {
        LanguageGuess::Japanese
    }
}
