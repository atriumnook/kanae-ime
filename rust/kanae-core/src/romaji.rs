//! ローマ字→かな。表の最長一致で読み、読めない綴りは文字のまま残して印を付ける。

use std::collections::{HashMap, HashSet};
use std::sync::{Arc, OnceLock};

const TABLE: &str = include_str!("../data/romaji.tsv");

/// 規則の1つ。`rest` は、かなにしたあと次の綴りの頭として残す分
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct RomajiRule {
    pub keys: String,
    pub kana: String,
    pub rest: String,
}

pub(crate) struct Table {
    map: HashMap<String, Output>,
    /// 表の綴りの途中まで(例: "ky")。まだ打ち終わっていないかの判断に使う
    prefixes: HashSet<String>,
    /// かなから綴り。同じかなに綴りがいくつもあれば、表で先にあるもの
    spellings: HashMap<String, String>,
    longest: usize,
}

struct Output {
    kana: String,
    rest: String,
}

impl Table {
    pub fn builtin() -> Arc<Self> {
        static T: OnceLock<Arc<Table>> = OnceLock::new();
        T.get_or_init(|| Arc::new(Self::new(&[]))).clone()
    }

    /// 組み込みの表に `rules` を重ねる。かなも残りも空の規則は、組み込みのものを消す
    pub fn new(rules: &[RomajiRule]) -> Self {
        let own: HashMap<&str, &RomajiRule> = rules.iter().map(|r| (r.keys.as_str(), r)).collect();
        let builtin = TABLE
            .lines()
            .filter(|l| !l.is_empty() && !l.starts_with('#'))
            .map(|l| l.split_once('\t').expect("romaji.tsv はタブ区切り"))
            .filter(|(keys, _)| !own.contains_key(keys))
            .map(|(keys, kana)| (keys, kana, ""));
        let mut table = Self {
            map: HashMap::new(),
            prefixes: HashSet::new(),
            spellings: HashMap::new(),
            longest: 1,
        };
        for (keys, kana, rest) in builtin {
            table.insert(keys, kana, rest);
        }
        for rule in rules {
            // 残りが減らない規則は、読み終わらなくなる
            let ends = rule.rest.len() < rule.keys.len();
            if ends && !(rule.kana.is_empty() && rule.rest.is_empty()) {
                table.insert(&rule.keys, &rule.kana, &rule.rest);
            }
        }
        table
    }

    fn insert(&mut self, keys: &str, kana: &str, rest: &str) {
        self.longest = self.longest.max(keys.len());
        if rest.is_empty() {
            let spelling = self.spellings.entry(kana.to_string());
            spelling.or_insert_with(|| keys.to_string());
        }
        let ends = keys.char_indices().skip(1).map(|(i, _)| i);
        self.prefixes.extend(ends.map(|i| keys[..i].to_string()));
        let output = Output {
            kana: kana.to_string(),
            rest: rest.to_string(),
        };
        self.map.insert(keys.to_string(), output);
    }

    /// 単独の n は後ろに母音や y が来うるので、「ん」とは決めない
    fn get(&self, keys: &str) -> Option<&Output> {
        self.map
            .get(keys)
            .filter(|output| keys != "n" || output.kana != "ん")
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct RomajiResult {
    pub kana: String,
    pub pending: String,
}

pub(crate) struct Parsed {
    pub kana: String,
    pub pending: String,
    /// ローマ字として読めず、`kana` に文字のまま残した英字の数
    pub unreadable: usize,
}

pub(crate) fn parse(table: &Table, input: &str) -> Parsed {
    let mut input = input.to_ascii_lowercase();
    let mut kana = String::new();
    let mut unreadable = 0;
    let mut at = 0;

    'next: while let Some(c) = input[at..].chars().next() {
        if !c.is_ascii() {
            kana.push(c);
            at += c.len_utf8();
            continue;
        }
        let rest = &input[at..];
        let ascii_len = rest.bytes().take_while(u8::is_ascii).count();
        let window = &rest[..ascii_len];
        for len in (1..=table.longest.min(window.len())).rev() {
            if let Some(output) = table.get(&window[..len]) {
                kana.push_str(&output.kana);
                at += len - output.rest.len();
                input.replace_range(at..at + output.rest.len(), &output.rest);
                continue 'next;
            }
        }
        // 打ちかけ。後ろに何もなければ保留する
        if table.prefixes.contains(rest) {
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
            unreadable += usize::from(c.is_ascii_alphabetic());
            kana.push(c);
        }
        at += 1;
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

/// 組み込みの表で読む。`finalize` が真なら末尾の "n" を「ん」にし、残りは打ったまま `kana` に入れる。
pub fn convert_romaji(input: String, finalize: bool) -> RomajiResult {
    convert(&Table::builtin(), &input, finalize)
}

pub(crate) fn convert(table: &Table, input: &str, finalize: bool) -> RomajiResult {
    let Parsed {
        mut kana,
        mut pending,
        ..
    } = parse(table, input);
    if finalize {
        let tail = std::mem::take(&mut pending);
        kana.push_str(if tail == "n" { "ん" } else { &tail });
    }
    RomajiResult { kana, pending }
}

/// かなを綴りに戻す。綴りのない字はそのまま残す
pub(crate) fn to_romaji(table: &Table, kana: &str) -> String {
    let spellings = &table.spellings;
    let mut out = String::new();
    let mut doubles = false;
    let mut rest = kana;
    while let Some(c) = rest.chars().next() {
        let one = c.len_utf8();
        let two = rest.chars().take(2).map(char::len_utf8).sum::<usize>();
        let hit = [two, one]
            .into_iter()
            .find_map(|len| Some((len, spellings.get(&rest[..len])?.as_str())));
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
