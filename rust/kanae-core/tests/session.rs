use kanae_core::{
    CandidateKind, Form, InputSession, LanguageGuess, Phase, Phrase, Pin, SessionUpdate, UserWord,
};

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
fn position(u: &SessionUpdate, surface: &str) -> u32 {
    let found = u.candidates.iter().position(|c| c.surface == surface);
    found.unwrap_or_else(|| panic!("{surface} がない: {:?}", u.candidates)) as u32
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
fn candidates_are_words_then_kana_without_duplicates() {
    let s = session();
    let u = kana(&s, "きょう");
    assert_eq!(surfaces(&u), ["今日", "京", "京都", "きょう", "キョウ"]);
    assert_eq!(u.candidates[2].kind, CandidateKind::Prediction);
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
    kana(&s, "きょう");
    let n = s.next_candidate().candidates.len();
    for _ in 1..n {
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
    let u = s.choose_candidate(99);
    assert_eq!((u.committed.as_str(), u.composing.as_str()), ("", "きょう"));
    let u = s.choose_candidate(2);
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

// ---- 文節 ----

/// 「きょうはきょうと」を 今日|は|京都 に分けた状態
fn converting(s: &InputSession) -> SessionUpdate {
    kana(s, "きょうはきょうと");
    s.next_candidate()
}
fn focused(u: &SessionUpdate) -> String {
    let r = u.focus.unwrap();
    let units: Vec<u16> = u.composing.encode_utf16().collect();
    String::from_utf16(&units[r.start as usize..r.end as usize]).unwrap()
}

#[test]
fn space_splits_into_segments_and_shows_the_focused_one() {
    let s = session();
    let u = converting(&s);
    assert_eq!(
        (u.composing.as_str(), u.phase),
        ("今日は京都", Phase::Converting)
    );
    assert_eq!(u.reading, "きょうはきょうと");
    assert_eq!(focused(&u), "今日");
    assert_eq!(surfaces(&u), ["今日", "京", "きょう", "キョウ"]);
}

#[test]
fn focus_moves_and_stops_at_both_ends() {
    let s = session();
    converting(&s);
    assert_eq!(focused(&s.focus_segment(false)), "今日");
    assert_eq!(focused(&s.focus_segment(true)), "は");
    let u = s.focus_segment(true);
    assert_eq!((focused(&u).as_str(), surfaces(&u)[0]), ("京都", "京都"));
    assert_eq!(focused(&s.focus_segment(true)), "京都");
    s.focus_segment(false);
    s.focus_segment(false);
    assert_eq!(s.next_candidate().composing, "京は京都");
}

#[test]
fn resizing_moves_the_boundary_and_keeps_earlier_choices() {
    let s = session();
    converting(&s);
    s.next_candidate(); // 京
    s.focus_segment(true);
    let u = s.resize_segment(true); // は → はき
    assert_eq!(
        (u.composing.as_str(), focused(&u).as_str()),
        ("京はきょうと", "はき")
    );
    let u = s.resize_segment(false);
    assert_eq!(
        (u.composing.as_str(), focused(&u).as_str()),
        ("京は京都", "は")
    );
}

#[test]
fn resizing_stops_at_one_character_and_at_the_end() {
    let s = session();
    kana(&s, "きょう");
    s.next_candidate();
    assert_eq!(focused(&s.resize_segment(true)), "今日");
    for _ in 0..5 {
        s.resize_segment(false);
    }
    let u = s.resize_segment(false);
    assert_eq!(focused(&u), "き");
    assert_eq!(s.commit().committed, "きょう");
}

#[test]
fn choosing_a_candidate_advances_and_the_last_one_commits() {
    let s = session();
    converting(&s);
    let u = s.choose_candidate(1);
    assert_eq!(
        (u.committed.as_str(), u.composing.as_str()),
        ("", "京は京都")
    );
    assert_eq!(focused(&u), "は");
    s.choose_candidate(0);
    let u = s.choose_candidate(2);
    assert_eq!(
        (u.committed.as_str(), u.composing.as_str()),
        ("京はキョウト", "")
    );
}

#[test]
fn segment_keys_do_nothing_outside_conversion() {
    let s = session();
    let before = kana(&s, "きょう");
    assert_eq!(s.focus_segment(true), before);
    assert_eq!(s.resize_segment(false), before);
}

// ---- もしかして、英字表記 ----

#[test]
fn common_misspelling_offers_the_right_word_marked_as_correction() {
    let s = session();
    let u = kana(&s, "しゅみれーしょん");
    let hit = u
        .candidates
        .iter()
        .find(|c| c.surface == "シミュレーション");
    assert_eq!(hit.unwrap().kind, CandidateKind::Correction);
    // 勝手には直さない
    assert_eq!(s.commit().committed, "しゅみれーしょん");
    kana(&s, "しゅみれーしょん");
    assert_ne!(s.next_candidate().composing, "シミュレーション");
}

fn word(reading: &str, surface: &str) -> UserWord {
    UserWord {
        reading: reading.into(),
        surface: surface.into(),
        pos: "名詞".into(),
    }
}

#[test]
fn registered_words_come_first_and_are_replaced_as_a_whole() {
    let s = session();
    assert_eq!(s.set_words(vec![word("きょう", "橋陽")]), 1);
    assert_eq!(kana(&s, "きょう").candidates[0].surface, "橋陽");
    s.reset();
    s.set_words(vec![]);
    let u = kana(&s, "きょう");
    assert!(!surfaces(&u).contains(&"橋陽"));
}

#[test]
fn a_phrase_is_offered_for_its_exact_reading() {
    let s = session();
    let phrase = |reading: &str, text: &str| Phrase {
        reading: reading.into(),
        text: text.into(),
    };
    s.set_phrases(vec![
        phrase("きょう", "1行目\n2行目"),
        phrase("addr", "東京都"),
    ]);
    let u = kana(&s, "きょう");
    assert_eq!(u.candidates[0].surface, "1行目\n2行目");
    assert_eq!(u.candidates[0].kind, CandidateKind::Phrase);
    assert_eq!(s.choose_candidate(0).committed, "1行目\n2行目");
    assert!(!s.undo_learning());
    s.reset();
    assert_ne!(
        kana(&s, "きょうと").candidates[0].kind,
        CandidateKind::Phrase
    );
    s.reset();
    assert_eq!(ascii(&s, "addr").candidates[0].surface, "東京都");
}

#[test]
fn undoing_a_commit_brings_back_what_was_being_chosen() {
    let s = session();
    assert_eq!(s.undo_commit(), None);
    // 変換して2番目を選んで確定
    kana(&s, "きょう");
    s.next_candidate();
    let chosen = s.next_candidate();
    assert_eq!(s.commit().committed, "京");
    let back = s.undo_commit().unwrap();
    assert_eq!(back, chosen);
    // 候補バーから選んで確定
    s.reset();
    kana(&s, "きょう");
    assert_eq!(s.choose_candidate(0).committed, "今日");
    let back = s.undo_commit().unwrap();
    assert_eq!(
        (back.composing.as_str(), back.phase),
        ("きょう", Phase::Typing)
    );
    // 英字は綴りのまま戻る
    s.reset();
    ascii(&s, "hello");
    assert_eq!(s.commit().committed, "hello");
    assert_eq!(s.undo_commit().unwrap().composing, "hello");
    // 次を打ったら、もう戻さない
    s.commit();
    s.input_kana("あ".into());
    assert_eq!(s.undo_commit(), None);
}

#[test]
fn reconverting_starts_from_the_text_as_it_is() {
    let s = session();
    let u = s.reconvert("京".into()).unwrap();
    assert_eq!((u.composing.as_str(), u.reading.as_str()), ("京", "きょう"));
    assert_eq!(u.phase, Phase::Converting);
    assert_eq!(s.commit().committed, "京");
    assert_eq!(s.reconvert("読めない".into()), None);
    assert_eq!(s.reconvert("今日\n".into()), None);
    kana(&s, "あ");
    assert_eq!(s.reconvert("今日".into()), None);
}

#[test]
fn previous_candidate_goes_back_and_wraps() {
    let s = session();
    kana(&s, "きょう");
    assert_eq!(s.previous_candidate().phase, Phase::Typing);
    s.next_candidate();
    s.next_candidate();
    assert_eq!(s.previous_candidate().selected, Some(0));
    let u = s.previous_candidate();
    assert_eq!(u.selected, Some(u.candidates.len() as u32 - 1));
}

#[test]
fn cancel_steps_back_from_conversion_to_reading_to_nothing() {
    let s = session();
    kana(&s, "きょう");
    s.next_candidate();
    let u = s.cancel();
    assert_eq!((u.phase, u.composing.as_str()), (Phase::Typing, "きょう"));
    let u = s.cancel();
    assert_eq!((u.composing.as_str(), u.committed.as_str()), ("", ""));
    assert!(u.candidates.is_empty());
}

#[test]
fn cancelling_a_reconversion_keeps_the_original_text() {
    let s = session();
    s.reconvert("今日".into()).unwrap();
    s.next_candidate();
    let u = s.cancel();
    assert_eq!((u.composing.as_str(), u.committed.as_str()), ("", "今日"));
    // 確定ではないので、取り消す対象にもしない
    assert!(s.undo_commit().is_none());
}

#[test]
fn function_keys_rewrite_the_whole_reading() {
    let s = session();
    ascii(&s, "gakkou");
    for (form, expected) in [
        (Form::Katakana, "ガッコウ"),
        (Form::HalfKatakana, "ｶﾞｯｺｳ"),
        (Form::HalfAlphabet, "gakkou"),
        (Form::HalfAlphabet, "GAKKOU"),
        (Form::FullAlphabet, "ｇａｋｋｏｕ"),
        (Form::Hiragana, "がっこう"),
        (Form::NextKana, "ガッコウ"),
        (Form::NextKana, "ｶﾞｯｺｳ"),
        (Form::NextKana, "がっこう"),
    ] {
        let u = s.transliterate(form);
        assert_eq!(
            (u.phase, u.composing.as_str()),
            (Phase::Converting, expected)
        );
    }
    s.transliterate(Form::Katakana);
    assert_eq!(s.commit().committed, "ガッコウ");
    assert_eq!(s.transliterate(Form::Katakana).composing, "");
}

#[test]
fn function_keys_rewrite_only_the_focused_segment() {
    let s = session();
    ascii(&s, "kyouha");
    let u = s.next_candidate();
    assert_eq!(u.composing, "今日は");
    if u.focus.unwrap().end == 3 {
        s.resize_segment(false);
    }
    let first = s.transliterate(Form::HalfAlphabet);
    assert!(first.composing.starts_with("kyou"), "{}", first.composing);
    let u = s.focus_segment(true);
    assert!(u.composing.starts_with("kyou"));
    assert_eq!(
        s.transliterate(Form::Katakana).composing.chars().last(),
        Some('ハ')
    );
}

fn pin(reading: &str, surface: &str) -> Pin {
    Pin {
        reading: reading.into(),
        surface: surface.into(),
    }
}

#[test]
fn a_pinned_candidate_stays_first() {
    let s = InputSession::new();
    kana(&s, "きょう");
    let at = position(&s.input_kana("".into()), "京");
    let found = s.pin_of(at).unwrap();
    assert_eq!(found, pin("きょう", "京"));
    // 出ている候補にも、すぐ当てはまる
    let u = s.set_pins(vec![found]);
    assert_eq!(u.candidates[0].surface, "京");
    assert!(u.candidates[0].is_pinned && !u.candidates[1].is_pinned);
    // 変換しても、文の途中の文節でも先頭に来る
    assert_eq!(s.next_candidate().composing, "京");
    s.reset();
    kana(&s, "きょうはあめ");
    let u = s.next_candidate();
    assert!(u.composing.starts_with('京'), "{}", u.composing);
    // 解除すると元の順に戻る。選んでいたものは変えない
    let u = s.set_pins(vec![]);
    assert!(u.composing.starts_with('京'));
    assert_eq!(u.candidates[0].surface, "今日");
}

#[test]
fn a_word_the_dictionary_does_not_have_can_be_pinned() {
    let s = InputSession::new();
    s.set_pins(vec![pin("かな", "哉"), pin("かな", "仮名")]);
    let u = kana(&s, "かな");
    assert_eq!(u.candidates[0].surface, "哉");
    assert_eq!(u.candidates[1].surface, "仮名");
    assert_eq!(s.choose_candidate(0).committed, "哉");
}

#[test]
fn english_words_are_completed_and_corrected() {
    let s = InputSession::new();
    let u = ascii(&s, "kotl");
    assert_eq!(u.candidates[0].surface, "kotl");
    assert_eq!(u.candidates[1].surface, "Kotlin");
    s.reset();
    let u = ascii(&s, "recieve");
    assert_eq!(u.candidates[1].surface, "receive");
    assert_eq!(u.candidates[1].kind, CandidateKind::Correction);
    // 英字を直接打つときは、打ったままの綴りを含めない
    let direct = s.suggest_english("recieve".into());
    assert_eq!(direct[0].surface, "receive");
}

#[test]
fn a_spelling_readable_in_both_languages_offers_the_english_word() {
    let s = InputSession::new();
    let u = ascii(&s, "take");
    assert_eq!(u.composing, "たけ");
    assert!(position(&u, "take") <= 4, "{:?}", u.candidates);
}

#[test]
fn katakana_words_offer_their_english_spelling() {
    let s = InputSession::new();
    assert_eq!(kana(&s, "くばねてぃす").candidates[0].surface, "Kubernetes");
    s.reset();
    // ふつうの語は、カタカナの次に出す
    let u = kana(&s, "さーばー");
    assert!(position(&u, "server") <= 1, "{:?}", u.candidates);
}

// ---- ローマ字の打ち間違い ----

#[test]
fn a_typo_leaves_only_the_unreadable_letter() {
    let s = session();
    let u = ascii(&s, "kyouhakypotoniikimasu");
    assert_eq!(u.composing, "きょうはkyぽとにいきます");
    assert_eq!(u.language, LanguageGuess::Japanese);
}

/// 空白キーは、英字のまま確定せずに変換する
#[test]
fn space_converts_around_a_typo() {
    let s = session();
    let u = ascii(&s, "kyouhaiitenkdesu");
    assert_eq!(u.composing, "きょうはいいてんkです");
    let u = s.next_candidate();
    assert_eq!((u.committed.as_str(), u.phase), ("", Phase::Converting));
    assert!(u.composing.starts_with("今日はいい"), "{}", u.composing);
}

/// 間違えた所まで消せば、残った子音の続きから打ち直せる
#[test]
fn a_typo_can_be_fixed_after_deleting_back_to_it() {
    let s = session();
    ascii(&s, "kyouhaiitenkdesu");
    s.backspace();
    assert_eq!(s.backspace().composing, "きょうはいいてんk");
    let u = ascii(&s, "idesu");
    assert_eq!(u.composing, "きょうはいいてんきです");
    assert_eq!(u.language, LanguageGuess::Japanese);
    // 消したあとにもう一度間違えても、同じ文の続きとみなす
    s.backspace();
    s.backspace();
    let u = ascii(&s, "dsu");
    assert_eq!(u.composing, "きょうはいいてんきdす");
    assert_eq!(u.language, LanguageGuess::Japanese);
}

#[test]
fn a_typo_is_not_learned() {
    let s = session();
    ascii(&s, "kyouhaiitenkdesu");
    s.commit();
    assert!(!s.undo_learning());
    ascii(&s, "kyouhaiitenkdesu");
    s.next_candidate();
    s.commit();
    assert!(!s.undo_learning());
    ascii(&s, "kyouhaiitenkidesu");
    s.commit();
    assert!(s.undo_learning());
}

/// 英字の混じった語を変換し直せる辞書
fn with_letters() -> InputSession {
    let dictionary = r#"{"entries":[
      {"reading":"きょうはsushi","surfaces":["今日はsushi"]},
      {"reading":"きょう","surfaces":["今日"]}
    ]}"#;
    InputSession::from_json(dictionary.into()).unwrap()
}

/// 確定した文字列を変換し直しているとき、初めからある英字はかなに読み替えない
#[test]
fn letters_in_a_reconverted_text_stay_letters() {
    let s = with_letters();
    s.reconvert("今日はsushi".into()).unwrap();
    assert_eq!(s.backspace().composing, "きょうはsushi");
    for shown in ["きょうはsush", "きょうはsus", "きょうはsu", "きょうはs"] {
        assert_eq!(s.backspace().composing, shown);
    }
}

/// 変換し直している途中で打ち間違えた分も、覚えない
#[test]
fn a_typo_added_to_a_reconverted_text_is_not_learned() {
    let s = with_letters();
    s.reconvert("今日はsushi".into()).unwrap();
    s.commit();
    assert!(s.undo_learning(), "初めからある英字は、打ち間違いではない");
    s.reconvert("今日".into()).unwrap();
    s.backspace();
    ascii(&s, "kdyou");
    s.commit();
    assert!(!s.undo_learning());
}

/// 打ちかけの子音を残したまま確定した分も、覚えない。末尾の n は「ん」になるので覚える
#[test]
fn a_consonant_left_at_the_end_is_not_learned() {
    let s = session();
    ascii(&s, "kyouhak");
    assert_eq!(s.commit().committed, "きょうはk");
    assert!(!s.undo_learning());
    ascii(&s, "hon");
    assert_eq!(s.commit().committed, "ほん");
    assert!(s.undo_learning());
}

/// 打ち間違いを学習しないのは日本語だけ。英単語は、変換しても候補を選んでも覚える
#[test]
fn only_typos_are_left_out_of_learning() {
    let s = InputSession::new();
    ascii(&s, "hello");
    s.next_candidate();
    s.commit();
    assert!(s.undo_learning());
    // 打ち間違えた読みの候補は、選んでも覚えない
    let u = ascii(&s, "kyouhaiitenkdesu");
    let kana = position(&u, "きょうはいいてんkです");
    s.choose_candidate(kana);
    assert!(!s.undo_learning());
    // 打ったままの綴りを選んだら、知らない英単語なので覚える
    let u = ascii(&s, "kyouhaiitenkdesu");
    s.choose_candidate(position(&u, "kyouhaiitenkdesu"));
    assert!(s.undo_learning());
}

/// 候補がたくさんあっても、綴りは5番目までに出す
#[test]
fn the_typed_spelling_is_offered_before_many_candidates() {
    let dictionary = r#"{"entries":[{"reading":"さくらqかな",
      "surfaces":["1","2","3","4","5","6","7","8"]}]}"#;
    let s = InputSession::from_json(dictionary.into()).unwrap();
    let u = ascii(&s, "sakuraqkana");
    assert!(position(&u, "sakuraqkana") <= 4, "{:?}", u.candidates);
}

/// 綴りを前に出すのは、英単語かもしれないときだけ。ほかは一番後ろ
#[test]
fn the_typed_spelling_stays_last_when_it_is_not_english() {
    let entry = |reading: &str| {
        format!(r#"{{"reading":"{reading}","surfaces":["1","2","3","4","5","6","7","8"]}}"#)
    };
    let entries = ["さくらな", "と", "きたけ"].map(entry).join(",");
    let s = InputSession::from_json(format!(r#"{{"entries":[{entries}]}}"#)).unwrap();
    let is_last = |u: &SessionUpdate, raw: &str| {
        assert_eq!(surfaces(u).last(), Some(&raw), "{raw}");
        s.reset();
    };
    is_last(&ascii(&s, "sakurana"), "sakurana");
    // 2文字の英単語は、日本語で打つことの方が多い
    is_last(&ascii(&s, "to"), "to");
    // かなの後ろに続けた綴り
    s.input_kana("き".into());
    is_last(&ascii(&s, "take"), "きtake");
}

/// 打っている途中で単語を登録しても、すぐに英語とみなす
#[test]
fn registering_a_word_while_typing_takes_effect_at_once() {
    let s = session();
    assert_eq!(ascii(&s, "sakuraqkana").language, LanguageGuess::Japanese);
    s.set_words(vec![UserWord {
        reading: "さくら".into(),
        surface: "SakuraqKana".into(),
        pos: "名詞".into(),
    }]);
    assert_eq!(s.next_candidate().language, LanguageGuess::English);
}

/// 知らない英単語を日本語とみなしても、綴りは見える所に出す。登録してあれば英語とみなす
#[test]
fn unknown_english_is_offered_as_typed_until_registered() {
    let s = session();
    let word = "sakuraqkana";
    let u = ascii(&s, word);
    assert_eq!(u.language, LanguageGuess::Japanese);
    assert!(position(&u, word) <= 4, "{:?}", u.candidates);
    s.reset();
    s.set_words(vec![UserWord {
        reading: "さくら".into(),
        surface: "SakuraqKana".into(),
        pos: "名詞".into(),
    }]);
    let u = ascii(&s, word);
    assert_eq!(u.language, LanguageGuess::English);
    assert_eq!(u.composing, word);
}

#[test]
fn caret_moves_inside_the_reading_and_edits_there() {
    let s = session();
    kana(&s, "きう");
    let u = s.move_caret(-1);
    assert_eq!((u.composing.as_str(), u.caret), ("きう", Some(1)));
    let u = kana(&s, "よ");
    assert_eq!((u.composing.as_str(), u.caret), ("きよう", Some(2)));
    let u = s.toggle_modifier();
    assert_eq!((u.composing.as_str(), u.caret), ("きょう", Some(2)));
    assert_eq!(surfaces(&u)[0], "今日");
    // 末尾まで戻ると、ふつうの入力に戻る
    assert_eq!(s.move_caret(5).caret, None);
    assert_eq!(kana(&s, "と").composing, "きょうと");
}

#[test]
fn caret_stops_at_both_ends_and_backspace_deletes_before_it() {
    let s = session();
    kana(&s, "あきう");
    assert_eq!(s.move_caret(-1).caret, Some(2));
    let u = s.backspace();
    assert_eq!((u.composing.as_str(), u.caret), ("あう", Some(1)));
    assert_eq!(s.move_caret(-9).caret, Some(0));
    assert_eq!(s.backspace().composing, "あう");
    assert_eq!(s.commit().committed, "あう");
}

#[test]
fn romaji_can_be_inserted_at_the_caret() {
    let s = session();
    ascii(&s, "kixu");
    s.reset();
    ascii(&s, "kiu");
    s.move_caret(-1);
    let u = ascii(&s, "ny");
    assert_eq!((u.composing.as_str(), u.caret), ("きnyう", Some(3)));
    let u = ascii(&s, "o");
    assert_eq!((u.composing.as_str(), u.caret), ("きにょう", Some(3)));
}

#[test]
fn a_typo_can_be_fixed_after_moving_the_caret_to_it() {
    let s = session();
    ascii(&s, "kyouhaiitenkdesu");
    let u = s.move_caret(-2);
    assert_eq!(
        (u.composing.as_str(), u.caret),
        ("きょうはいいてんkです", Some(9))
    );
    // 通り過ぎて戻っても、字は変わらない
    for by in [-1, 1, 2, -2] {
        assert_eq!(s.move_caret(by).composing, "きょうはいいてんkです");
    }
    let u = ascii(&s, "i");
    assert_eq!(
        (u.composing.as_str(), u.caret),
        ("きょうはいいてんきです", Some(9))
    );
    assert_eq!(s.commit().committed, "きょうはいいてんきです");
}

#[test]
fn converting_and_undo_take_the_whole_reading() {
    let s = session();
    kana(&s, "きょう");
    s.move_caret(-2);
    let u = s.next_candidate();
    assert_eq!((u.composing.as_str(), u.caret), ("今日", None));
    // 変換中は動かない
    assert_eq!(s.move_caret(-1).phase, Phase::Converting);
    s.commit();
    assert_eq!(s.undo_commit().unwrap().composing, "今日");
    s.cancel();
    s.move_caret(-1);
    assert_eq!(s.choose_candidate(0).committed, "今日");
    // 英語と判定した綴りの中は動かない
    ascii(&s, "github");
    assert_eq!(s.move_caret(-1).caret, None);
}
