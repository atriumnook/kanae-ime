use kanae_core::{CandidateKind, InputSession, LanguageGuess, SessionUpdate};

const DICT: &str = r#"{"entries":[
  {"reading":"きょう","surfaces":["今日","京"]},
  {"reading":"きょうと","surfaces":["京都"]},
  {"reading":"ぎっとはぶ","surfaces":["GitHub"]}
]}"#;

fn session() -> InputSession {
    InputSession::from_json(DICT.into()).unwrap()
}
fn kana(s: &InputSession, t: &str) -> SessionUpdate {
    t.chars()
        .map(|c| s.input_kana(c.to_string()))
        .last()
        .unwrap()
}
fn ascii(s: &InputSession, t: &str) -> SessionUpdate {
    t.chars()
        .map(|c| s.input_ascii(c.to_string()))
        .last()
        .unwrap()
}
fn surfaces(u: &SessionUpdate) -> Vec<&str> {
    u.candidates.iter().map(|c| c.surface.as_str()).collect()
}

#[test]
fn flick_kana_composes_and_commits_as_is() {
    let s = session();
    let u = kana(&s, "きょう");
    assert_eq!((u.composing.as_str(), u.committed.as_str()), ("きょう", ""));
    let u = s.commit();
    assert_eq!((u.composing.as_str(), u.committed.as_str()), ("", "きょう"));
    assert!(u.candidates.is_empty());
}

#[test]
fn candidates_are_exact_then_kana_then_prediction_without_duplicates() {
    let s = session();
    let u = kana(&s, "きょう");
    assert_eq!(surfaces(&u), ["今日", "京", "きょう", "キョウ", "京都"]);
    assert_eq!(u.candidates[4].kind, CandidateKind::Prediction);
}

#[test]
fn english_spelling_from_kana() {
    let s = session();
    assert_eq!(surfaces(&kana(&s, "ぎっとはぶ"))[0], "GitHub");
}

/// 辞書にない「今日は」も、前方の最長一致とかなの組で出す
#[test]
fn longest_prefix_plus_kana() {
    let s = session();
    assert_eq!(surfaces(&kana(&s, "きょうは"))[0], "今日は");
}

#[test]
fn space_cycles_candidates_and_next_input_commits_selection() {
    let s = session();
    kana(&s, "きょう");
    let u = s.next_candidate();
    assert_eq!((u.composing.as_str(), u.selected), ("今日", Some(0)));
    let u = s.next_candidate();
    assert_eq!((u.composing.as_str(), u.selected), ("京", Some(1)));
    let u = s.input_kana("は".into());
    assert_eq!((u.committed.as_str(), u.composing.as_str()), ("京", "は"));
    assert_eq!(u.selected, None);
}

#[test]
fn cycling_wraps_around() {
    let s = session();
    let n = kana(&s, "きょう").candidates.len();
    for _ in 0..n {
        s.next_candidate();
    }
    assert_eq!(s.next_candidate().selected, Some(0));
}

#[test]
fn commit_after_selection_commits_the_surface() {
    let s = session();
    kana(&s, "きょう");
    s.next_candidate();
    assert_eq!(s.commit().committed, "今日");
}

#[test]
fn tapping_a_candidate_commits_it_and_bad_index_is_ignored() {
    let s = session();
    kana(&s, "きょう");
    let u = s.commit_candidate(99);
    assert_eq!((u.committed.as_str(), u.composing.as_str()), ("", "きょう"));
    let u = s.commit_candidate(4);
    assert_eq!((u.committed.as_str(), u.composing.as_str()), ("京都", ""));
}

#[test]
fn modifier_key_cycles_like_standard_flick_keyboards() {
    for (from, cycle) in [
        ("か", vec!["が", "か"]),
        ("は", vec!["ば", "ぱ", "は"]),
        ("つ", vec!["っ", "づ", "つ"]),
        ("う", vec!["ぅ", "ゔ", "う"]),
        ("や", vec!["ゃ", "や"]),
        ("わ", vec!["ゎ", "わ"]),
        ("ん", vec!["ん"]),
    ] {
        let s = session();
        s.input_kana(from.into());
        for want in cycle {
            assert_eq!(s.toggle_modifier().composing, want, "{from}");
        }
    }
    assert_eq!(session().toggle_modifier().composing, "");
}

#[test]
fn romaji_shows_kana_with_pending_tail() {
    let s = session();
    assert_eq!(ascii(&s, "ky").composing, "ky");
    let u = ascii(&s, "ou");
    assert_eq!(u.composing, "きょう");
    assert_eq!(u.language, LanguageGuess::Japanese);
    assert_eq!(surfaces(&u)[0], "今日");
}

#[test]
fn romaji_trailing_n_becomes_kana_on_commit() {
    let s = session();
    assert_eq!(ascii(&s, "hon").composing, "ほn");
    assert_eq!(s.commit().committed, "ほん");
}

#[test]
fn english_is_kept_as_typed() {
    let s = session();
    let u = ascii(&s, "Kotlin");
    assert_eq!(
        (u.composing.as_str(), u.language),
        ("Kotlin", LanguageGuess::English)
    );
    assert_eq!(u.candidates[0].surface, "Kotlin");
    assert_eq!(s.commit().committed, "Kotlin");
}

/// 判定が外れても、打ったままの綴りとかなのどちらも候補から選べる
#[test]
fn both_readings_stay_available() {
    let s = session();
    assert!(surfaces(&ascii(&s, "take")).contains(&"take"));
    s.reset();
    assert!(surfaces(&ascii(&s, "game")).contains(&"がめ"));
}

#[test]
fn backspace_removes_what_is_visible() {
    let s = session();
    ascii(&s, "kyo");
    assert_eq!(s.backspace().composing, "き");
    assert_eq!(ascii(&s, "k").composing, "きk");
    assert_eq!(s.backspace().composing, "き");
    assert_eq!(s.backspace().composing, "");
    assert_eq!(s.backspace().composing, "");

    ascii(&s, "test");
    assert_eq!(s.backspace().composing, "てs");
}

#[test]
fn backspace_after_conversion_returns_to_reading() {
    let s = session();
    kana(&s, "きょう");
    s.next_candidate();
    let u = s.backspace();
    assert_eq!((u.composing.as_str(), u.selected), ("きょう", None));
}

#[test]
fn kana_and_romaji_can_be_mixed() {
    let s = session();
    ascii(&s, "kyou");
    assert_eq!(kana(&s, "は").composing, "きょうは");
    assert_eq!(ascii(&s, "ne").composing, "きょうはね");
}

#[test]
fn reset_drops_everything() {
    let s = session();
    kana(&s, "きょう");
    let u = s.reset();
    assert_eq!((u.committed.as_str(), u.composing.as_str()), ("", ""));
    assert_eq!(s.commit().committed, "");
}

#[test]
fn broken_dictionary_is_an_error_and_builtin_loads() {
    assert!(InputSession::from_json("{".into()).is_err());
    assert_eq!(surfaces(&kana(&InputSession::new(), "きょう"))[0], "今日");
}

/// ローマ字として読めない綴りから、壊れたかな(こtぃん など)を候補に出さない
#[test]
fn unreadable_spelling_offers_no_broken_kana() {
    assert_eq!(surfaces(&ascii(&session(), "Kotlin")), ["Kotlin"]);
}
