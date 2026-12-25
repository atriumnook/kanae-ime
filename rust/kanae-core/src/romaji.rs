//! ローマ字→かな。表の最長一致で読み、読めない綴りは文字のまま残して印を付ける。

use std::collections::{HashMap, HashSet};
use std::sync::OnceLock;

const TABLE: &str = include_str!("../data/romaji.tsv");
const MAX_KEY: usize = 4;

struct Table {
    map: HashMap<&'static str, &'static str>,
    /// 表の綴りの途中まで(例: "ky")。まだ打ち終わっていないかの判断に使う
    prefixes: HashSet<&'static str>,
    /// かなから綴り。同じかなに綴りがいくつもあれば、表で先にあるもの
    spellings: HashMap<&'static str, &'static str>,
}

fn table() -> &'static Table {
    static T: OnceLock<Table> = OnceLock::new();
    T.get_or_init(|| {
        let mut map = HashMap::new();
        let mut prefixes = HashSet::new();
        let mut spellings = HashMap::new();
        for line in TABLE
            .lines()
            .filter(|l| !l.is_empty() && !l.starts_with('#'))
        {
            let (key, kana) = line.split_once('\t').expect("romaji.tsv はタブ区切り");
            debug_assert!(key.is_ascii() && key.len() <= MAX_KEY);
            map.insert(key, kana);
            spellings.entry(kana).or_insert(key);
            for i in 1..key.len() {
                prefixes.insert(&key[..i]);
            }
        }
        Table {
            map,
            prefixes,
            spellings,
        }
    })
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct RomajiResult {
    pub kana: String,
    pub pending: String,
}

pub(crate) struct Parsed {
    pub kana: String,
    pub pending: String,
    /// ローマ字として読めなかった英字があった
    pub unreadable: bool,
}

pub(crate) fn parse(input: &str) -> Parsed {
    let t = table();
    let lower = input.to_ascii_lowercase();
    let mut kana = String::new();
    let mut unreadable = false;
    let mut rest = lower.as_str();

    'next: while let Some(c) = rest.chars().next() {
        if !c.is_ascii() {
            kana.push(c);
            rest = &rest[c.len_utf8()..];
            continue;
        }
        let ascii_len = rest.bytes().take_while(u8::is_ascii).count();
        let window = &rest[..ascii_len];
        for len in (1..=MAX_KEY.min(window.len())).rev() {
            let key = &window[..len];
            // 単独の n は後ろに母音や y が来うるので、ここでは決めない
            if key == "n" {
                continue;
            }
            if let Some(k) = t.map.get(key) {
                kana.push_str(k);
                rest = &rest[len..];
                continue 'next;
            }
        }
        // 打ちかけ。後ろに何もなければ保留する
        if t.prefixes.contains(rest) {
            return Parsed {
                kana,
                pending: rest.to_string(),
                unreadable,
            };
        }
        let b = window.as_bytes();
        let next = b.get(1).copied();
        if c == 'n' {
            kana.push('ん');
        } else if next == Some(b[0]) && is_sokuon_consonant(b[0]) || window.starts_with("tch") {
            kana.push('っ');
        } else {
            unreadable |= c.is_ascii_alphabetic();
            kana.push(c);
        }
        rest = &rest[1..];
    }
    Parsed {
        kana,
        pending: String::new(),
        unreadable,
    }
}

/// "ll" は英単語の綴りとみなし、促音にしない
fn is_sokuon_consonant(b: u8) -> bool {
    b.is_ascii_lowercase() && !b"aiueonl".contains(&b)
}

/// `finalize` が真なら末尾の "n" を「ん」にし、残りは打ったまま `kana` に入れる。
pub fn convert_romaji(input: String, finalize: bool) -> RomajiResult {
    let Parsed {
        mut kana,
        mut pending,
        ..
    } = parse(&input);
    if finalize {
        let tail = std::mem::take(&mut pending);
        kana.push_str(if tail == "n" { "ん" } else { &tail });
    }
    RomajiResult { kana, pending }
}

/// かなを綴りに戻す。綴りのない字はそのまま残す
pub(crate) fn to_romaji(kana: &str) -> String {
    let spellings = &table().spellings;
    let mut out = String::new();
    let mut doubles = false;
    let mut rest = kana;
    while let Some(c) = rest.chars().next() {
        let one = c.len_utf8();
        let two = rest.chars().take(2).map(char::len_utf8).sum::<usize>();
        let hit = [two, one]
            .into_iter()
            .find_map(|len| Some((len, *spellings.get(&rest[..len])?)));
        let after = rest[one..].chars().next();
        if c == 'っ' && !doubles && after.is_some_and(|c| !"っあいうえおん".contains(c)) {
            doubles = true;
            rest = &rest[one..];
            continue;
        }
        let (len, spelling) = match hit {
            _ if c == 'ん' => {
                let splits = after.is_some_and(|c| "あいうえおやゆよなにぬねのん".contains(c));
                (one, if splits { "n'" } else { "n" })
            }
            Some(hit) => hit,
            None => (one, &rest[..one]),
        };
        if std::mem::take(&mut doubles) {
            out.push_str(&spelling[..spelling.chars().next().map_or(0, char::len_utf8)]);
        }
        out.push_str(spelling);
        rest = &rest[len..];
    }
    out
}
