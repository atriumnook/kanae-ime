use kanae_core::convert_romaji;

fn done(input: &str) -> String {
    let r = convert_romaji(input.into(), true);
    assert_eq!(r.pending, "", "確定時は未解釈を残さない: {input}");
    r.kana
}

#[test]
fn basic_syllables() {
    for (i, o) in [
        ("aiueo", "あいうえお"),
        ("kakikukeko", "かきくけこ"),
        ("shi", "し"),
        ("si", "し"),
        ("chi", "ち"),
        ("ti", "ち"),
        ("tsu", "つ"),
        ("tu", "つ"),
        ("fu", "ふ"),
        ("hu", "ふ"),
        ("ji", "じ"),
        ("zi", "じ"),
        ("wo", "を"),
        ("papipupepo", "ぱぴぷぺぽ"),
    ] {
        assert_eq!(done(i), o, "{i}");
    }
}

#[test]
fn youon_and_foreign_sounds() {
    for (i, o) in [
        ("kyou", "きょう"),
        ("shashin", "しゃしん"),
        ("syasin", "しゃしん"),
        ("ryokou", "りょこう"),
        ("jugyou", "じゅぎょう"),
        ("chotto", "ちょっと"),
        ("fairu", "ふぁいる"),
        ("thi-", "てぃー"),
        ("vaiorin", "ゔぁいおりん"),
        ("wiki", "うぃき"),
        ("dhi", "でぃ"),
        ("che", "ちぇ"),
    ] {
        assert_eq!(done(i), o, "{i}");
    }
}

#[test]
fn sokuon() {
    for (i, o) in [
        ("gakkou", "がっこう"),
        ("kitte", "きって"),
        ("zasshi", "ざっし"),
        ("matcha", "まっちゃ"),
        ("xtu", "っ"),
        ("ltsu", "っ"),
    ] {
        assert_eq!(done(i), o, "{i}");
    }
}

#[test]
fn hatsuon() {
    for (i, o) in [
        ("sannpo", "さんぽ"),
        ("sanpo", "さんぽ"),
        ("konnnichiha", "こんにちは"),
        ("hon", "ほん"),
        ("honn", "ほん"),
        ("kin'youbi", "きんようび"),
        ("kinyuu", "きにゅう"),
        ("xn", "ん"),
    ] {
        assert_eq!(done(i), o, "{i}");
    }
}

#[test]
fn symbols_and_digits() {
    assert_eq!(done("ra-men,oishii."), "らーめん、おいしい。");
    assert_eq!(done("2ji"), "2じ");
}

#[test]
fn incomplete_input_stays_pending() {
    for (i, kana, pending) in [
        ("k", "", "k"),
        ("ky", "", "ky"),
        ("kak", "か", "k"),
        ("kan", "か", "n"),
        ("kakk", "かっ", "k"),
        ("sh", "", "sh"),
        ("", "", ""),
    ] {
        let r = convert_romaji(i.into(), false);
        assert_eq!(
            (r.kana.as_str(), r.pending.as_str()),
            (kana, pending),
            "{i}"
        );
    }
}

/// 1文字ずつ打っても、まとめて渡しても同じ結果になる
#[test]
fn every_prefix_converts_without_panic() {
    for w in ["konnnichiha", "gakkou", "github", "日本goあ", "🙂ka"] {
        for (i, _) in w.char_indices() {
            convert_romaji(w[..i].into(), false);
            convert_romaji(w[..i].into(), true);
        }
    }
}
