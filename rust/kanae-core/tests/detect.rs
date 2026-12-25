use kanae_core::{LanguageGuess::*, detect_language};

#[test]
fn japanese() {
    for w in [
        "konnnichiha",
        "kyou",
        "shashin",
        "toukyou",
        "gakkou",
        "arigatou",
        "watashi",
        "nihongo",
        "ra-men",
        "kin'youbi",
        "to",
        "no",
        "node",
        "are",
        "take",
        "kaki",
        "matcha",
        "kyouhaiitennki",
    ] {
        assert_eq!(detect_language(w.into()), Japanese, "{w}");
    }
}

#[test]
fn unreadable_spelling_is_english() {
    for w in [
        "test", "hello", "android", "kotlin", "string", "world", "class", "python", "rust",
        "compile",
    ] {
        assert_eq!(detect_language(w.into()), English, "{w}");
    }
}

#[test]
fn leading_capital_is_english() {
    for w in ["Kanae", "Tokyo", "GitHub", "K", "API"] {
        assert_eq!(detect_language(w.into()), English, "{w}");
    }
}

/// ローマ字としても読めてしまう技術用語は、語の一覧で判定する
#[test]
fn known_terms_are_english() {
    for w in [
        "github", "git", "file", "code", "the", "ubuntu", "table", "release", "were", "like",
        "database", "language", "online",
    ] {
        assert_eq!(detect_language(w.into()), English, "{w}");
    }
}

#[test]
fn paths_and_identifiers_are_english() {
    for w in ["a_b", "src/main", "user@", "foo.rs", "c++"] {
        assert_eq!(detect_language(w.into()), English, "{w}");
    }
}

#[test]
fn too_short_is_undecided() {
    for w in ["", "k", "sh", "ky", "n", "12"] {
        assert_eq!(detect_language(w.into()), Undecided, "{w}");
    }
}

/// 日本語を打っている途中で英語表示に化けない
#[test]
fn no_flicker_to_english_while_typing_japanese() {
    for w in [
        "konnnichiha",
        "gakkou",
        "shuppatsu",
        "kyouhaiitennki",
        "chotto",
        "jyunbi",
        "ryokou",
        "watashihasoreniki",
        "sorehamadewakaranai",
        "imagenzai",
        "atarashiikikai",
        "onegaishimasu",
    ] {
        for i in 1..=w.len() {
            assert_ne!(detect_language(w[..i].into()), English, "{}", &w[..i]);
        }
    }
}
