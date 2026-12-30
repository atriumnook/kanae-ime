//! 簡易な日英判定。規則と語の一覧だけで決める。

use std::collections::HashSet;
use std::sync::OnceLock;

use crate::english;
use crate::romaji::{Table, parse};

/// ローマ字としても読めてしまうが、英語として打つことが多い語
const ENGLISH_WORDS: &str = include_str!("../data/english_words.txt");
/// 2列目が、技術用語や商品名の英字の表記
const ENGLISH_TERMS: &str = include_str!("../data/english_terms.tsv");

/// 読めない綴りがあっても、かながこの数だけあれば、日本語の打ち間違いとみなす。
/// 読めない英字1つにつき、かなが `KANA_PER_LETTER` 以上あることも条件にする。
/// 英単語の打ち間違いと未知の英単語が日本語に化けず、短い文節の打ち間違いも拾える値を、例文で測って決めた
const MIN_KANA: usize = 4;
const KANA_PER_LETTER: usize = 3;
/// 記号なしでつないだ英単語とみなす、前の語の長さ。短い語は、日本語の綴りの始まりと重なる
const MIN_JOINED: usize = 3;
/// 「.」の後ろがこれなら、サイトのアドレスかファイル名
const ENDINGS: &[&str] = &[
    "com", "jp", "co", "net", "org", "io", "dev", "txt", "pdf", "kt", "rs", "py", "html", "md",
    "csv", "xlsx", "docx", "pptx", "png", "jpg", "zip", "js", "json",
];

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

fn english_terms() -> &'static [&'static str] {
    static T: OnceLock<Vec<&'static str>> = OnceLock::new();
    T.get_or_init(|| {
        ENGLISH_TERMS
            .lines()
            .filter(|l| !l.starts_with('#'))
            .filter_map(|l| l.split('\t').nth(1))
            .collect()
    })
}

pub fn detect_language(input: String) -> LanguageGuess {
    guess(&Table::builtin(), &[], "", &input)
}

/// `input` がどちらの言語か。`before` はその前に続いている、かなに決まった部分。
/// `own` は自分で登録した英字の語
pub(crate) fn guess(table: &Table, own: &[String], before: &str, input: &str) -> LanguageGuess {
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
    let parsed = parse(table, input);
    if parsed.unreadable > 0 {
        let kana = count_kana(before) + count_kana(&parsed.kana);
        let has_enough_kana = kana >= MIN_KANA.max(parsed.unreadable * KANA_PER_LETTER);
        if has_enough_kana && !is_like_english(own, before.is_empty(), input) {
            LanguageGuess::Japanese
        } else {
            LanguageGuess::English
        }
    } else if parsed.kana.is_empty() {
        LanguageGuess::Undecided
    } else {
        LanguageGuess::Japanese
    }
}

/// 拍の数に近づけるため、小さい字は数えない
fn count_kana(text: &str) -> usize {
    let is_kana =
        |c: &char| !c.is_ascii() && c.is_alphabetic() && !"ぁぃぅぇぉゃゅょゎ".contains(*c);
    text.chars().filter(is_kana).count()
}

/// ローマ字として読めない `input` を、英語として打っていそうか
fn is_like_english(own: &[String], is_whole: bool, input: &str) -> bool {
    if input.contains(|c: char| c.is_ascii_uppercase()) || english::is_word(input) {
        return true;
    }
    // 日本語の途中なら、たまたま英単語の始まりや打ち間違いと重なっただけとみなす
    if !is_whole {
        return false;
    }
    let is_known_prefix = |typed: &str| {
        english::is_prefix(typed)
            || own.iter().any(|w| english::has_prefix(w, typed))
            || english_terms()
                .iter()
                .any(|w| english::has_prefix(w, typed))
    };
    is_known_prefix(input)
        || is_address(input)
        || is_joined(input, is_known_prefix)
        || english::is_nearly_prefix(input)
}

/// サイトのアドレスか、ファイル名
fn is_address(input: &str) -> bool {
    let ending = input.rsplit_once('.').map(|(_, ending)| ending);
    input.starts_with("www.") || ending.is_some_and(|e| ENDINGS.contains(&e))
}

/// 「open-source」「what's」「sourcecode」のように、英単語だけをつないだものか、その打ちかけ
fn is_joined(input: &str, is_known_prefix: impl Fn(&str) -> bool) -> bool {
    let parts: Vec<&str> = input
        .split(|c: char| !c.is_ascii_alphabetic() && c != '\'')
        .map(|part| part.strip_suffix("'s").unwrap_or(part))
        .map(|part| part.trim_matches('\''))
        .filter(|part| !part.is_empty())
        .collect();
    match parts.as_slice() {
        [] => false,
        [only] if is_known_prefix(only) => true,
        [only] => (MIN_JOINED..only.len()).any(|at| {
            let (head, tail) = only.split_at(at);
            english::is_word(head) && is_known_prefix(tail)
        }),
        // 2文字までは、「e-mail」「re-use」の一部とみなす
        [words @ .., last] => {
            words.iter().all(|w| w.len() <= 2 || english::is_word(w)) && is_known_prefix(last)
        }
    }
}
