//! 例文と英単語に機械的に誤りを入れ、日本語と英語の見分けを数で確かめる。
//!
//! 読めない綴りを日本語とみなすのは、打ち間違いを直すためだけ。英語として正しい入力は1件も日本語に変えない。

use std::collections::BTreeSet;

use kanae_core::{LanguageGuess, convert_romaji, detect_language};

const WORDS: &str = include_str!("../data/english_dictionary.txt");
const SENTENCES: &str = "kyouhaiitenkidesu ashitanokaigihasanjikaradesu \
    sorehachottomuzukashiitoomoimasu konpyu-ta-wotsukattekudasai otsukaresamadesu \
    kakuninshitekaranirenrakushimasu shiryouwookuttekudasai densyagaokureteimasu \
    gohanwotabetemasu nihongonyuuryokunorensyuudesu raishuunoyoteiwooshietekudasai \
    kaimononiittekimasu purintonoinsatsugadekimasen atarashiisumahowokaimashita \
    eigawomimashita yoroshikuonegaishimasu arigatougozaimasu watashihagakuseidesu \
    syuumatsuhaamerashii ichidotameshitemite sumimasen wakarimashita chottomatte \
    gakkouniikimasu toukyouekidematteru benkyousuru tabemono hashirimawaru \
    shinbunwoyomu jitenshanokagi byouinniiku ryokougatanoshimi \
    ohayougozaimasu.kyoumoyoroshikuonegaishimasu hai,wakarimashita. 10jinimatteimasu \
    ra-mengatabetai su-pa-niiku";
const NAMES: &str = "kanagawa kanagawaken tanaka yamada sakura hatena yahoo shiryou kaigiroku \
    gijiroku mitsumori seikyuusho tokyo osaka asahikawa takahashi memo koutsuuhi";
const ENDINGS: &str = "com jp co.jp ne.jp go.jp net org io dev txt pdf kt rs py html md csv \
    xlsx docx png jpg zip js json";
/// 単語の一覧にない、技術用語や商品名
const UNKNOWN: &str = "kubectl javascriptcore typescriptreact tensorflowlite elasticsearch postgresql \
    webassembly cloudflare supabase playwright vitest nextjs tailwindcss anthropic \
    huggingface databricks snowflakedb tailscale letsencrypt homebrew ripgrep zellij \
    alacritty hyprland clangformat gradlew androidx jetpackcompose datastoragemanager \
    getelementbyid setonclicklistener inputmethodservice keyboardcontroller \
    googlecloudplatform microservices serverlessframework multitenancy observability \
    opentelemetry grafanalabs prometheusoperator deserialization memoization \
    parallelization internationalisation unsubscribeall bitwarden obsidian raycast \
    vercel netlify figma notionhq duolingo spotify airbnb strava mercari rakutenichiba \
    paidy kintone sansan freee moneyforward gboard swiftkey nagamochi zenzai mozcdic \
    termux magisk shizuku tasker nothingphone xiaomi oneplus redmi hisense logitech \
    keychron realforce topre anker belkin";

fn words(count: usize) -> Vec<String> {
    WORDS.lines().take(count).map(str::to_lowercase).collect()
}

fn is_unreadable(typed: &str) -> bool {
    let kana = convert_romaji(typed.into(), false).kana;
    kana.contains(|c: char| c.is_ascii_alphabetic())
}

fn is_japanese(typed: &str) -> bool {
    detect_language(typed.into()) == LanguageGuess::Japanese
}

/// ローマ字として読めないのに、日本語とみなしたもの
fn mistaken(typed: impl IntoIterator<Item = String>) -> Vec<String> {
    typed
        .into_iter()
        .filter(|w| is_unreadable(w) && is_japanese(w))
        .collect()
}

/// 1か所の誤り: 隣のキー、隣も一緒、抜け、入れ替わり。間違えた所のすぐ後ろの位置を添える
fn typos(word: &str) -> BTreeSet<(usize, String)> {
    let keys = word.as_bytes();
    let mut out = BTreeSet::new();
    let mut add = |at: usize, typed: Vec<u8>| {
        out.insert((at.min(typed.len()), String::from_utf8(typed).unwrap()));
    };
    for (i, &key) in keys.iter().enumerate() {
        let (head, tail) = (&keys[..i], &keys[i + 1..]);
        for near in neighbors(key) {
            add(i + 1, [head, &[near], tail].concat());
            add(i + 2, [head, &[key, near], tail].concat());
        }
        add(i, [head, tail].concat());
        if let [next, rest @ ..] = tail
            && *next != key
        {
            add(i + 2, [head, &[*next, key], rest].concat());
        }
    }
    out
}

fn neighbors(key: u8) -> Vec<u8> {
    const ROWS: [&[u8]; 3] = [b"qwertyuiop", b"asdfghjkl", b"zxcvbnm"];
    let place = |key: u8| {
        ROWS.iter().enumerate().find_map(|(row, keys)| {
            let column = keys.iter().position(|&k| k == key)?;
            Some((row as i32, column as i32 * 2 + row as i32))
        })
    };
    let Some((row, column)) = place(key) else {
        return Vec::new();
    };
    let is_near = |k: &u8| {
        place(*k).is_some_and(|(r, c)| *k != key && (r - row).abs() <= 1 && (c - column).abs() <= 2)
    };
    (b'a'..=b'z').filter(is_near).collect()
}

/// 語を、ほかの語と組にする。並びは決まっている
fn pairs() -> impl Iterator<Item = (String, String)> {
    let words = words(3000);
    (0..words.len()).filter_map(move |i| {
        let (a, b) = (words[i].clone(), words[i * 7919 % words.len()].clone());
        let is_plain = |w: &str| w.len() > 2 && !w.contains('\'');
        (is_plain(&a) && is_plain(&b)).then_some((a, b))
    })
}

#[test]
fn every_english_word_and_its_beginnings_stay_english() {
    assert_eq!(mistaken(words(usize::MAX)), [""; 0]);
    let beginnings = words(8000).into_iter().step_by(7);
    let beginnings = beginnings.flat_map(|w| {
        (1..=w.len())
            .map(|n| w[..n].to_string())
            .collect::<Vec<_>>()
    });
    assert_eq!(mistaken(beginnings), [""; 0]);
}

#[test]
fn english_words_with_marks_and_digits_stay_english() {
    let marked = words(3000).into_iter().flat_map(|w| {
        [
            "{}'s", "{}.", "{},", "{}?", "{}!", "{}2", "{}-2", "re-{}", "e-{}",
        ]
        .map(|f| f.replace("{}", &w))
    });
    assert_eq!(mistaken(marked), [""; 0]);
}

#[test]
fn joined_english_words_stay_english() {
    for mark in ["-", ".", "", ","] {
        let joined = pairs().map(|(a, b)| format!("{a}{mark}{b}"));
        let mistaken = mistaken(joined);
        assert!(
            mistaken.is_empty(),
            "{mark:?} {}件 {:?}",
            mistaken.len(),
            &mistaken[..mistaken.len().min(9)]
        );
    }
}

#[test]
fn addresses_and_file_names_stay_english() {
    let names: Vec<String> = NAMES
        .split_whitespace()
        .map(str::to_string)
        .chain(words(300))
        .collect();
    let with_ending = names
        .iter()
        .flat_map(|n| ENDINGS.split_whitespace().map(move |e| format!("{n}.{e}")));
    let sites = names
        .iter()
        .flat_map(|n| ["com", "jp", "co.jp"].map(|e| format!("www.{n}.{e}")));
    let mistaken = mistaken(with_ending.chain(sites));
    assert!(
        mistaken.is_empty(),
        "{}件 {:?}",
        mistaken.len(),
        &mistaken[..mistaken.len().min(9)]
    );
}

/// 英単語を打ち間違えたときは、直後も打ち終わりも英語のまま
#[test]
fn mistyped_english_words_stay_english() {
    let typed = words(8000).into_iter().step_by(61).filter(|w| w.len() > 5);
    let typed = typed.flat_map(|w| {
        let each = typos(&w).into_iter();
        each.flat_map(|(at, t)| [t[..(at + 1).min(t.len())].to_string(), t])
            .collect::<Vec<_>>()
    });
    let mistaken = mistaken(typed);
    assert!(
        mistaken.is_empty(),
        "{}件 {:?}",
        mistaken.len(),
        &mistaken[..mistaken.len().min(9)]
    );
}

/// 日本語の打ち間違いは、短い文節の一部を除いて日本語のまま
#[test]
fn mistyped_japanese_stays_japanese() {
    let all: Vec<String> = SENTENCES
        .split_whitespace()
        .flat_map(typos)
        .map(|(_, t)| t)
        .filter(|t| is_unreadable(t))
        .collect();
    let lost: Vec<&String> = all.iter().filter(|t| !is_japanese(t)).collect();
    println!("英語とみなした打ち間違い {}/{}", lost.len(), all.len());
    // 97.2% を下回ったら、見分け方を変えた影響を確かめる
    assert!(
        lost.len() * 1000 <= all.len() * 28,
        "{}/{} {lost:?}",
        lost.len(),
        all.len()
    );
}

/// 正しく読める綴りの判定は、打ち間違いの扱いに左右されない
#[test]
fn readable_spelling_stays_japanese() {
    for sentence in SENTENCES.split_whitespace() {
        assert!(is_japanese(sentence), "{sentence}");
    }
}

/// 一覧にない英単語は、日本語とみなすことがある。増えたら、見分け方を変えた影響を確かめる
#[test]
fn unknown_english_rarely_becomes_japanese() {
    let mistaken = mistaken(UNKNOWN.split_whitespace().map(str::to_string));
    assert!(mistaken.len() <= 3, "{mistaken:?}");
}

/// アドレスは、終わりまで打つ前も英語のまま
#[test]
fn an_address_stays_english_while_typing() {
    let site = "www.kanagawa.lg.jp";
    let beginnings = (1..=site.len()).map(|n| site[..n].to_string());
    assert_eq!(mistaken(beginnings), [""; 0]);
}

/// 用語の表にある語は、打っている途中も英語のまま。「uninstall」は、英単語の一覧にない
#[test]
fn every_term_and_its_beginnings_stay_english() {
    let table = include_str!("../data/english_terms.tsv");
    let rows = table.lines().filter(|l| !l.starts_with('#'));
    let terms = rows.map(|l| l.split('\t').nth(1).unwrap().to_lowercase());
    let beginnings = terms.flat_map(|t| {
        let ends = t.char_indices().map(|(i, c)| i + c.len_utf8());
        ends.map(|n| t[..n].to_string()).collect::<Vec<_>>()
    });
    assert_eq!(mistaken(beginnings), [""; 0]);
}
