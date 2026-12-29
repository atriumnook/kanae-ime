//! 自分で足すローマ字の規則と、英字の並び。

use kanae_core::{
    InputSession, LetterLayout, RomajiRule, TableError, letter_layout_to_json, parse_letter_layout,
    parse_romaji_rules, romaji_rules_to_json,
};

fn rule(keys: &str, kana: &str, rest: &str) -> RomajiRule {
    RomajiRule {
        keys: keys.into(),
        kana: kana.into(),
        rest: rest.into(),
    }
}

fn typed(rules: &[RomajiRule], keys: &str) -> String {
    let s = InputSession::new();
    s.set_romaji_rules(rules.to_vec());
    let last = keys.chars().map(|c| s.input_ascii(c.into())).last();
    last.unwrap().composing
}

#[test]
fn reads_the_table_of_google_japanese_input() {
    let text = "a\tあ\ntt\tっ\tt\r\n\nKZ\tかん\n;\tっ\n";
    assert_eq!(
        parse_romaji_rules(text.into()).unwrap(),
        [
            rule("a", "あ", ""),
            rule("tt", "っ", "t"),
            rule("kz", "かん", ""),
            rule(";", "っ", ""),
        ]
    );
}

#[test]
fn json_round_trip() {
    let rules = vec![rule("tt", "っ", "t"), rule("la", "ら", "")];
    let json = romaji_rules_to_json(rules.clone());
    assert_eq!(parse_romaji_rules(json).unwrap(), rules);
}

#[test]
fn broken_lines_are_reported() {
    let line = |text: &str| parse_romaji_rules(text.into()).unwrap_err();
    assert_eq!(line("a\tあ\nか\tか"), TableError::Invalid { line: 2 });
    // 残りが減らない規則は、いつまでも読み終わらない
    assert_eq!(line("a\tあ\ta"), TableError::Invalid { line: 1 });
    assert_eq!(line("{\"rules\": 1}"), TableError::Invalid { line: 0 });
}

#[test]
fn own_rules_are_laid_over_the_builtin_table() {
    let azik = [
        rule("kz", "かん", ""),
        rule("la", "ら", ""),
        rule("q", "ん", ""),
        rule("syasin", "写真", ""),
    ];
    assert_eq!(typed(&azik, "kzji"), "かんじ");
    assert_eq!(typed(&azik, "laka"), "らか");
    assert_eq!(typed(&azik, "aqa"), "あんあ");
    assert_eq!(typed(&azik, "kyouhasyasin"), "きょうは写真");
    // 消した規則は、読めない綴りになる
    assert_eq!(typed(&[rule("ka", "", "")], "kakaka"), "kakaka");
}

#[test]
fn the_rest_starts_the_next_spelling() {
    let rules = [rule("tt", "っ", "t"), rule("mb", "ん", "b")];
    assert_eq!(typed(&rules, "atta"), "あった");
    assert_eq!(typed(&rules, "samba"), "さんば");
    assert_eq!(typed(&rules, "samb"), "さんb");
}

#[test]
fn layout_round_trip_and_missing_letters() {
    let layout = |bottom: &str| LetterLayout {
        name: "大西配列".into(),
        rows: vec!["qlu,.fwryp".into(), "eiao-ktnsh".into(), bottom.into()],
    };
    let good = layout("zxcv;gdmjb");
    let json = letter_layout_to_json(good.clone());
    assert_eq!(parse_letter_layout(json).unwrap(), good);
    for broken in ["zxcv;gdmj", "zxcv;gdmj/", "zxcv;gdmjj"] {
        let json = letter_layout_to_json(layout(broken));
        assert!(parse_letter_layout(json).is_err(), "{broken}");
    }
}
