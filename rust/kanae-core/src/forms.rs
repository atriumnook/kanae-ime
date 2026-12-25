//! 読みを、かな・カナ・英字の形に書き換える。物理キーボードの F6 から F10 の中身。

use crate::dictionary::to_katakana;
use crate::romaji::{Table, convert, to_romaji};

/// [`NextKana`](Form::NextKana) は、いまの形を見て ひらがな → カタカナ → 半角カタカナ と進む(無変換キー)
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Form {
    Hiragana,
    Katakana,
    HalfKatakana,
    FullAlphabet,
    HalfAlphabet,
    NextKana,
}

const FULL_KANA: &str = "ヲァィゥェォャュョッーアイウエオカキクケコサシスセソタチツテトナニヌネノハヒフヘホマミムメモヤユヨラリルレロワン";
const HALF_PUNCTUATION: [(char, char); 5] = [
    ('。', '｡'),
    ('「', '｢'),
    ('」', '｣'),
    ('、', '､'),
    ('・', '･'),
];

impl Form {
    /// `spelling` は打ったローマ字。`now` がすでにその形なら、英字は大文字と小文字を順に替える
    pub(crate) fn apply(self, reading: &str, spelling: &str, now: &str) -> String {
        let choices = match self {
            Form::Hiragana => vec![reading.to_string()],
            Form::Katakana => vec![to_katakana(reading)],
            Form::HalfKatakana => vec![to_half_katakana(reading)],
            Form::HalfAlphabet => cases(spelling),
            Form::FullAlphabet => cases(spelling).iter().map(|s| to_full_width(s)).collect(),
            Form::NextKana => vec![
                reading.to_string(),
                to_katakana(reading),
                to_half_katakana(reading),
            ],
        };
        let next = choices.iter().position(|c| c == now).map_or(0, |i| i + 1);
        choices[next % choices.len()].clone()
    }
}

/// 打ったまま、すべて小文字、すべて大文字、先頭だけ大文字。同じ形は1度だけ
fn cases(spelling: &str) -> Vec<String> {
    let lower = spelling.to_ascii_lowercase();
    let mut capital = lower.clone();
    if let Some(first) = capital.get_mut(..1) {
        first.make_ascii_uppercase();
    }
    let mut out: Vec<String> = Vec::new();
    for s in [
        spelling.to_string(),
        lower,
        spelling.to_ascii_uppercase(),
        capital,
    ] {
        if !out.contains(&s) {
            out.push(s);
        }
    }
    out
}

fn to_full_width(text: &str) -> String {
    text.chars()
        .map(|c| match c {
            ' ' => '\u{3000}',
            '!'..='~' => char::from_u32(c as u32 + 0xFEE0).unwrap_or(c),
            _ => c,
        })
        .collect()
}

/// 半角にない字(ゎ など)は全角のまま残す
fn to_half_katakana(kana: &str) -> String {
    let mut out = String::new();
    for c in to_katakana(kana).chars() {
        let (base, mark) = split_mark(c);
        let half = FULL_KANA.chars().position(|k| k == base);
        match half.and_then(|i| char::from_u32(0xFF66 + i as u32)) {
            Some(h) => {
                out.push(h);
                out.extend(mark);
            }
            None => {
                let other = HALF_PUNCTUATION.iter().find(|(full, _)| *full == c);
                out.push(other.map_or(c, |(_, half)| *half));
            }
        }
    }
    out
}

/// 濁点と半濁点を離す
fn split_mark(c: char) -> (char, Option<char>) {
    let before = |n: u32| char::from_u32(c as u32 - n).unwrap_or(c);
    match c {
        'ヴ' => ('ウ', Some('ﾞ')),
        'ガ' | 'ギ' | 'グ' | 'ゲ' | 'ゴ' | 'ザ' | 'ジ' | 'ズ' | 'ゼ' | 'ゾ' | 'ダ' | 'ヂ'
        | 'ヅ' | 'デ' | 'ド' | 'バ' | 'ビ' | 'ブ' | 'ベ' | 'ボ' => (before(1), Some('ﾞ')),
        'パ' | 'ピ' | 'プ' | 'ペ' | 'ポ' => (before(2), Some('ﾟ')),
        _ => (c, None),
    }
}

/// 打った綴りのうち、読みの `start` 文字目から `len` 文字分にあたる所。
/// `kana` は綴りの残っていない読みで、`ascii` がその後ろに続く。綴りがわからない分は、かなから作る。
pub(crate) fn spelling(table: &Table, kana: &str, ascii: &str, start: usize, len: usize) -> String {
    let known = kana.chars().count();
    let end = start + len;
    let part: String = kana.chars().skip(start).take(len).collect();
    let from = start.max(known) - known;
    let to = end.max(known) - known;
    let typed = match (cut(table, ascii, from), cut(table, ascii, to)) {
        (Some(a), Some(b)) => ascii[a..b].to_string(),
        // 1つの綴りの途中で文節が切れている
        _ => {
            let all = convert(table, ascii, true).kana;
            to_romaji(
                table,
                &all.chars().skip(from).take(to - from).collect::<String>(),
            )
        }
    };
    to_romaji(table, &part) + &typed
}

/// 読みの `chars` 文字目が、綴りの何バイト目から始まるか
fn cut(table: &Table, ascii: &str, chars: usize) -> Option<usize> {
    let read = |s: &str| convert(table, s, true).kana;
    let all = read(ascii);
    (0..=ascii.len())
        .filter(|&i| ascii.is_char_boundary(i))
        .find(|&i| {
            let head = read(&ascii[..i]);
            head.chars().count() == chars && all.strip_prefix(&head) == Some(&read(&ascii[i..]))
        })
}

#[cfg(test)]
mod tests {
    use super::*;

    fn typed(kana: &str, ascii: &str, start: usize, len: usize) -> String {
        spelling(&Table::builtin(), kana, ascii, start, len)
    }

    #[test]
    fn half_width_kana_splits_the_marks() {
        assert_eq!(to_half_katakana("がっこう、ぱーてぃー。ゔ"), "ｶﾞｯｺｳ､ﾊﾟｰﾃｨｰ｡ｳﾞ");
    }

    #[test]
    fn full_width_alphabet() {
        assert_eq!(to_full_width("Ab 1-!"), "Ａｂ　１－！");
    }

    #[test]
    fn alphabet_cycles_through_the_cases() {
        let f = |now: &str| Form::HalfAlphabet.apply("てすと", "tesuto", now);
        assert_eq!(f("てすと"), "tesuto");
        assert_eq!(f("tesuto"), "TESUTO");
        assert_eq!(f("TESUTO"), "Tesuto");
        assert_eq!(f("Tesuto"), "tesuto");
    }

    #[test]
    fn finds_the_typed_spelling_of_a_segment() {
        // しゃしんを|とった
        let ascii = "syasinwototta";
        assert_eq!(typed("", ascii, 0, 5), "syasinwo");
        assert_eq!(typed("", ascii, 5, 3), "totta");
        assert_eq!(typed("", "konnna", 0, 2), "konn");
        // 綴りの途中(し|ゃ)で切れていたら、かなから作る
        assert_eq!(typed("", "syasin", 0, 1), "si");
    }

    #[test]
    fn makes_up_the_spelling_of_kana() {
        assert_eq!(typed("かって", "kita", 0, 5), "kattekita");
        assert_eq!(typed("きゃんあ", "", 0, 4), "kyan'a");
    }
}
