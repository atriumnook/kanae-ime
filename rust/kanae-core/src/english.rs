//! 英単語の続きの予測と、綴りの訂正。

use std::cmp::Ordering;
use std::sync::OnceLock;

use crate::converter::{CandidateKind, Entry};

/// よく使う順。綴りの大文字と小文字は、ふだん書くとおり
const WORDS: &str = include_str!("../data/english_dictionary.txt");
const MAX_SUGGESTIONS: usize = 8;
const MAX_WORD: usize = 24;
/// 訂正は、同じくらいよく使う語の予測より後ろに置く
const PENALTY_LIKELY: u32 = 4;
const PENALTY_UNLIKELY: u32 = 16;

struct Word {
    text: &'static str,
    /// 小さいほどよく使う
    rank: u32,
}

/// 大文字と小文字を区別せずに並べたもの
fn words() -> &'static [Word] {
    static W: OnceLock<Vec<Word>> = OnceLock::new();
    W.get_or_init(|| {
        let mut words: Vec<Word> = WORDS
            .lines()
            .zip(1..)
            .map(|(text, rank)| Word { text, rank })
            .collect();
        words.sort_by(|a, b| compare(a.text, b.text));
        words
    })
}

fn compare(a: &str, b: &str) -> Ordering {
    let lower = |b: u8| b.to_ascii_lowercase();
    a.bytes().map(lower).cmp(b.bytes().map(lower))
}

fn starting_with(prefix: &str) -> &'static [Word] {
    let words = words();
    let start = words.partition_point(|w| compare(w.text, prefix).is_lt());
    let len = words[start..].partition_point(|w| has_prefix(w.text, prefix));
    &words[start..start + len]
}

pub(crate) fn has_prefix(word: &str, prefix: &str) -> bool {
    word.get(..prefix.len())
        .is_some_and(|head| head.eq_ignore_ascii_case(prefix))
}

fn find(word: &str) -> Option<&'static Word> {
    let words = words();
    let at = words.binary_search_by(|w| compare(w.text, word)).ok()?;
    Some(&words[at])
}

pub(crate) fn is_word(word: &str) -> bool {
    find(word).is_some()
}

/// 英単語か、その打ちかけ
pub(crate) fn is_prefix(typed: &str) -> bool {
    !starting_with(typed).is_empty()
}

/// 1か所直せば、英単語かその打ちかけになるか
pub(crate) fn is_nearly_prefix(typed: &str) -> bool {
    let word = typed.to_ascii_lowercase();
    let bytes = word.as_bytes();
    let is_known = |parts: &[&[u8]]| String::from_utf8(parts.concat()).is_ok_and(|w| is_prefix(&w));
    typed.len() <= MAX_WORD
        && (0..=bytes.len())
            // 直す所より前が英単語の始まりでなければ、その先を直しても英単語にならない
            .take_while(|&i| is_known(&[&bytes[..i]]))
            .any(|i| {
                let (head, tail) = bytes.split_at(i);
                let rest = tail.get(1..).unwrap_or_default();
                let is_swapped =
                    matches!(tail, [a, b, rest @ ..] if is_known(&[head, &[*b, *a], rest]));
                is_swapped
                    || is_known(&[head, rest])
                    || (b'a'..=b'z')
                        .chain(*b"'")
                        .any(|c| is_known(&[head, &[c], rest]) || is_known(&[head, &[c], tail]))
            })
}

/// `word` の続きと、間違いを直したもの。`own` は自分で登録した語で、当てはまれば先に出す
pub(crate) fn suggest(word: &str, own: &[String]) -> Vec<Entry> {
    let is_letter = |c: char| c.is_ascii_alphabetic() || c == '\'';
    if !(2..=MAX_WORD).contains(&word.len()) || !word.chars().all(is_letter) {
        return Vec::new();
    }
    let mut found: Vec<(u32, String, CandidateKind)> = Vec::new();
    for text in own.iter().filter(|w| has_prefix(w, word)) {
        found.push((0, text.clone(), CandidateKind::Prediction));
    }
    for w in starting_with(word) {
        // 「github」には「GitHub」を真っ先に出す
        let rank = if w.text.len() == word.len() {
            0
        } else {
            w.rank
        };
        found.push((rank, in_case_of(word, w.text), CandidateKind::Prediction));
    }
    if word.len() > 2 && !is_word(word) {
        found.extend(corrections(word));
    }
    found.sort_by_key(|(score, ..)| *score);
    let mut out: Vec<Entry> = Vec::new();
    for (_, text, kind) in found {
        if text != word && !out.iter().any(|e| e.surface == text) {
            out.push(Entry::own(text, kind));
            if out.len() == MAX_SUGGESTIONS {
                break;
            }
        }
    }
    out
}

/// 1か所だけ違う語。1文字抜けた、多い、違う、隣と入れ替わった
fn corrections(typed: &str) -> Vec<(u32, String, CandidateKind)> {
    let word = typed.to_ascii_lowercase();
    let bytes = word.as_bytes();
    let mut out = Vec::new();
    let mut check = |candidate: Vec<u8>, penalty: u32| {
        let text = String::from_utf8(candidate).unwrap_or_default();
        if let Some(w) = find(&text).filter(|w| w.text.len() > 1) {
            let score = w.rank.saturating_mul(penalty);
            out.push((score, in_case_of(typed, w.text), CandidateKind::Correction));
        }
    };
    for i in 0..=bytes.len() {
        let (head, tail) = bytes.split_at(i);
        if let [_, rest @ ..] = tail {
            let doubled = i > 0 && bytes[i] == bytes[i - 1];
            check([head, rest].concat(), penalty(doubled));
        }
        if let [a, b, rest @ ..] = tail {
            check([head, &[*b, *a], rest].concat(), PENALTY_LIKELY);
        }
        for c in (b'a'..=b'z').chain(*b"'") {
            if let [wrong, rest @ ..] = tail
                && *wrong != c
            {
                let near = are_neighbors(*wrong, c);
                check([head, &[c], rest].concat(), penalty(near));
            }
            let doubles = i > 0 && bytes[i - 1] == c;
            check([head, &[c], tail].concat(), penalty(doubles || c == b'\''));
        }
    }
    out
}

fn penalty(is_likely: bool) -> u32 {
    if is_likely {
        PENALTY_LIKELY
    } else {
        PENALTY_UNLIKELY
    }
}

/// QWERTY で隣り合うキーか
fn are_neighbors(a: u8, b: u8) -> bool {
    const ROWS: [&[u8]; 3] = [b"qwertyuiop", b"asdfghjkl", b"zxcvbnm"];
    let place = |key: u8| {
        ROWS.iter().enumerate().find_map(|(row, keys)| {
            let column = keys.iter().position(|&k| k == key)?;
            // 下の段ほど、半分ずつ右にずれている
            Some((row as i32, column as i32 * 2 + row as i32))
        })
    };
    let (Some((r1, c1)), Some((r2, c2))) = (place(a), place(b)) else {
        return false;
    };
    (r1 - r2).abs() <= 1 && (c1 - c2).abs() <= 2
}

/// 打った大文字に合わせる
fn in_case_of(typed: &str, word: &str) -> String {
    let is_upper = |s: &str| !s.contains(|c: char| c.is_ascii_lowercase());
    if typed.len() > 1 && is_upper(typed) {
        return word.to_ascii_uppercase();
    }
    let mut out = word.to_string();
    let is_plain = !word.contains(|c: char| c.is_ascii_uppercase());
    if is_plain && typed.starts_with(|c: char| c.is_ascii_uppercase()) {
        out[..1].make_ascii_uppercase();
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    fn surfaces(word: &str) -> Vec<String> {
        suggest(word, &[]).into_iter().map(|e| e.surface).collect()
    }

    #[test]
    fn completes_with_common_words_first() {
        assert!(surfaces("hel").iter().take(4).any(|w| w == "help"));
        assert!(surfaces("kube").contains(&"Kubernetes".into()));
        assert_eq!(surfaces("github")[0], "GitHub");
        assert!(surfaces("x").is_empty() && surfaces("src/").is_empty());
    }

    #[test]
    fn corrects_one_mistake() {
        for (wrong, right) in [
            ("teh", "the"),
            ("recieve", "receive"),
            ("becuase", "because"),
            ("adress", "address"),
            ("dont", "don't"),
            ("tommorrow", "tomorrow"),
            ("fucntion", "function"),
        ] {
            assert_eq!(surfaces(wrong)[0], right, "{wrong}");
        }
        // 正しい綴りは直さない
        let kinds = suggest("form", &[]);
        assert!(kinds.iter().all(|e| e.kind == CandidateKind::Prediction));
    }

    #[test]
    fn keeps_the_typed_case() {
        assert_eq!(surfaces("Teh")[0], "The");
        assert_eq!(surfaces("TEH")[0], "THE");
        assert!(surfaces("Hel").contains(&"Help".into()));
        assert_eq!(surfaces("iphon")[0], "iPhone");
    }

    #[test]
    fn own_words_come_first() {
        let own = ["Heliosphere".to_string()];
        assert_eq!(suggest("hel", &own)[0].surface, "Heliosphere");
    }
}
