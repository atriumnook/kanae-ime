//! 本物の Mozc とつないだ試験。
//!
//! `native/mozc-bridge/build.sh linux` で作った .so の場所を KANAE_MOZC_LIBRARY に入れて動かす。
//! なければ何も確かめずに通る。
//! 辞書の版で変わりうる細かな順位は見ず、変換、学習、その取り消しが働くことだけを確かめる。
#![cfg(not(target_os = "android"))]

use std::sync::{Mutex, MutexGuard};

use kanae_core::{
    CandidateKind, ConverterKind, InputSession, LiveSettings, Phase, SessionUpdate, UserWord,
};

/// Mozc は学習の置き場所をプロセスに1つしか持たないので、試験を1つずつ動かす
static ONE_AT_A_TIME: Mutex<()> = Mutex::new(());

struct Fixture {
    session: InputSession,
    _guard: MutexGuard<'static, ()>,
}

/// Linux 用の .so は作るのに時間がかかるので、CI では飛ばす。端末用の .so は device-check.py が確かめる
fn open() -> Option<Fixture> {
    let Ok(library) = std::env::var("KANAE_MOZC_LIBRARY") else {
        eprintln!("KANAE_MOZC_LIBRARY がないので飛ばす");
        return None;
    };
    let guard = ONE_AT_A_TIME.lock().unwrap_or_else(|e| e.into_inner());
    let profile = std::env::temp_dir().join(format!("kanae-mozc-{}", std::process::id()));
    std::fs::create_dir_all(&profile).unwrap();
    let session = InputSession::with_mozc(library, profile.to_str().unwrap().into()).unwrap();
    session.clear_learning();
    session.set_live(LiveSettings {
        enabled: true,
        delay_ms: 250,
        min_chars: 3,
    });
    Some(Fixture {
        session,
        _guard: guard,
    })
}

fn kana(s: &InputSession, t: &str) -> SessionUpdate {
    t.chars().map(|c| s.input_kana(c.into())).last().unwrap()
}
fn index(u: &SessionUpdate, surface: &str) -> u32 {
    let found = u.candidates.iter().position(|c| c.surface == surface);
    found.unwrap_or_else(|| panic!("{surface} がない: {:?}", u.candidates)) as u32
}
fn first(s: &InputSession, reading: &str) -> String {
    let surface = kana(s, reading).candidates[0].surface.clone();
    s.reset();
    surface
}

#[test]
fn converts_sentences_into_segments() {
    let Some(f) = open() else { return };
    let s = &f.session;
    assert_eq!(s.converter(), ConverterKind::Mozc);
    kana(s, "きょうはいいてんきですね");
    let u = s.convert_live();
    assert_eq!(
        (u.composing.as_str(), u.phase),
        ("今日はいい天気ですね", Phase::Live)
    );
    let u = s.next_candidate();
    assert_eq!(u.composing, "今日はいい天気ですね");
    assert_eq!(u.focus.unwrap().end, 3);
    assert_eq!(s.commit().committed, "今日はいい天気ですね");
}

#[test]
fn moving_the_boundary_changes_the_words() {
    let Some(f) = open() else { return };
    let s = &f.session;
    kana(s, "きょうはいしゃにいく");
    s.next_candidate();
    // 先頭の文節をいったん1文字まで縮め、「きょう」と「きょうは」に広げる
    for _ in 0..5 {
        s.resize_segment(false);
    }
    s.resize_segment(true);
    for (longer, first) in [(true, "今日"), (true, "今日は"), (false, "今日")] {
        let u = s.resize_segment(longer);
        assert!(u.composing.starts_with(first), "{}", u.composing);
        assert_eq!(u.focus.unwrap().end as usize, first.chars().count());
    }
}

#[test]
fn learns_a_choice_and_forgets_it_when_undone() {
    let Some(f) = open() else { return };
    let s = &f.session;
    let before = first(s, "きしゃ");
    assert_ne!(before, "喜捨");

    kana(s, "きしゃ");
    let u = s.next_candidate();
    s.choose_candidate(index(&u, "喜捨"));
    s.reset();
    assert_eq!(first(s, "きしゃ"), "喜捨");

    s.clear_learning();
    kana(s, "きしゃ");
    let u = s.next_candidate();
    s.choose_candidate(index(&u, "喜捨"));
    assert!(s.undo_learning());
    assert!(!s.undo_learning(), "2回目は取り消すものがない");
    assert_eq!(first(s, "きしゃ"), before);
}

#[test]
fn tapped_and_live_commits_can_be_undone_too() {
    let Some(f) = open() else { return };
    let s = &f.session;
    let before = first(s, "きしゃ");
    let u = kana(s, "きしゃ");
    s.choose_candidate(index(&u, "帰社"));
    assert!(s.undo_learning());
    assert_eq!(first(s, "きしゃ"), before);

    kana(s, "きしゃの");
    s.convert_live();
    kana(s, "ほうへ");
    assert!(s.commit().committed.ends_with("ほうへ"));
    assert!(s.undo_learning());
}

#[test]
fn nothing_is_undone_once_something_else_is_typed() {
    let Some(f) = open() else { return };
    let s = &f.session;
    kana(s, "きしゃ");
    s.commit();
    kana(s, "あ");
    assert!(!s.undo_learning());
}

#[test]
fn omitted_marks_are_looked_up_only_when_asked() {
    let Some(f) = open() else { return };
    let s = &f.session;
    let offers = |reading: &str| {
        let candidates = kana(s, reading).candidates;
        s.reset();
        candidates
    };
    let surfaces =
        |reading: &str| -> Vec<String> { offers(reading).into_iter().map(|c| c.surface).collect() };
    let usual = surfaces("はしる");
    assert!(!surfaces("かつこう").contains(&"学校".into()));
    s.set_loose(true);
    let found = offers("かつこう");
    let school = found.iter().find(|c| c.surface == "学校").unwrap();
    assert_eq!(school.kind, CandidateKind::Correction);
    assert_eq!(first(s, "ありかとう"), "ありがとう");
    assert_eq!(first(s, "てんき"), "天気", "打ったとおりの語が先");
    assert_eq!(surfaces("はしる")[0], usual[0]);
    // 文節の読みは、打ったままで残る
    kana(s, "ありかとう");
    let u = s.next_candidate();
    assert_eq!(
        (u.composing.as_str(), u.reading.as_str()),
        ("ありがとう", "ありかとう")
    );
    s.reset();
    s.set_loose(false);
    assert!(!surfaces("かつこう").contains(&"学校".into()));
}

#[test]
fn private_fields_neither_learn_nor_reveal() {
    let Some(f) = open() else { return };
    let s = &f.session;
    let before = first(s, "きしゃ");
    let choose = |surface| {
        kana(s, "きしゃ");
        let u = s.next_candidate();
        s.choose_candidate(index(&u, surface));
        s.reset();
    };
    s.set_private(true);
    choose("喜捨");
    s.set_private(false);
    assert_eq!(first(s, "きしゃ"), before);
    choose("喜捨");
    s.set_private(true);
    assert_eq!(first(s, "きしゃ"), before);
    s.set_private(false);
}

#[test]
fn misreadings_are_marked_as_corrections() {
    use kanae_core::CandidateKind::Correction;
    let Some(f) = open() else { return };
    let s = &f.session;
    for (typed, right) in [
        ("ふいんき", "雰囲気"),
        ("しゅみれーしょん", "シミュレーション"),
        ("こみにゅけーしょん", "コミュニケーション"),
    ] {
        let u = kana(s, typed);
        assert_eq!(
            u.candidates[index(&u, right) as usize].kind,
            Correction,
            "{typed}"
        );
        s.reset();
    }
}

#[test]
fn english_words_from_kana_stay_on_top_and_digits_are_half_width() {
    let Some(f) = open() else { return };
    let s = &f.session;
    assert_eq!(first(s, "ぎっとはぶ"), "GitHub");
    kana(s, "ぎっとはぶ");
    assert_eq!(s.next_candidate().composing, "GitHub");
    s.reset();
    kana(s, "12がつ25にち");
    assert_eq!(s.next_candidate().composing, "12月25日");
}

/// 1打鍵で待たせてよいのは 16ms。端末は遅いので、手元ではその数分の一に収まることを見る
#[test]
fn every_keystroke_is_fast() {
    let Some(f) = open() else { return };
    let s = &f.session;
    let text =
        "わたしのなまえはなかのですきょうはとてもいいてんきなのでさんぽにいきたいとおもいます";
    let mut times = Vec::new();
    for _ in 0..5 {
        for c in text.chars() {
            let start = std::time::Instant::now();
            s.input_kana(c.into());
            s.convert_live();
            times.push(start.elapsed());
        }
        s.commit();
    }
    times.sort();
    let (p95, max) = (times[times.len() * 95 / 100], times[times.len() - 1]);
    println!("予測と自動変換の合計: p95 = {p95:?}, 最大 = {max:?}");
    assert!(p95.as_millis() < 50, "{p95:?}");
}

#[test]
fn registered_words_convert_with_their_part_of_speech() {
    let Some(f) = open() else { return };
    let s = &f.session;
    let word = |reading: &str, surface: &str, pos: &str| UserWord {
        reading: reading.into(),
        surface: surface.into(),
        pos: pos.into(),
    };
    let accepted = s.set_words(vec![
        word("かなえる", "金恵瑠", "人名"),
        word("ぐぐ", "ググ", "動詞ラ行五段"),
        word("きょう", "今日", "抑制単語"),
        word("ほげ", "ホゲ会", "知らない品詞"),
        word("", "読みなし", "名詞"),
    ]);
    assert_eq!(accepted, 4);
    kana(s, "かなえるさんとはなす");
    assert_eq!(s.next_candidate().composing, "金恵瑠さんと話す");
    s.reset();
    kana(s, "ほげ");
    let u = s.next_candidate();
    index(&u, "ホゲ会");
    s.reset();
    kana(s, "きょう");
    let u = s.next_candidate();
    assert!(u.candidates.iter().all(|c| c.surface != "今日"), "{u:?}");
    s.reset();
    s.set_words(vec![]);
    assert_eq!(first(s, "きょう"), "今日");
}

#[test]
fn reconverts_committed_text() {
    let Some(f) = open() else { return };
    let s = &f.session;
    for (text, reading) in [("記者", "きしゃ"), ("今日は歯医者", "きょうははいしゃ")]
    {
        let u = s.reconvert(text.into()).unwrap();
        assert_eq!((u.composing.as_str(), u.reading.as_str()), (text, reading));
        s.reset();
    }
    for text in ["カタカナ", "ひらがな", "hello", "12月", "😀", "GitHubで"] {
        println!(
            "{text}: {:?}",
            s.reconvert(text.into()).map(|u| (u.composing, u.reading))
        );
        s.reset();
    }
}

#[test]
fn undoing_a_commit_also_undoes_its_learning() {
    let Some(f) = open() else { return };
    let s = &f.session;
    let before = first(s, "きしゃ");
    kana(s, "きしゃのきしゃ");
    s.convert_live();
    let live = s.next_candidate();
    let committed = s.commit().committed;
    let back = s.undo_commit().unwrap();
    assert_eq!(
        (&back.composing, &back.reading, back.phase),
        (&committed, &live.reading, Phase::Converting)
    );
    s.reset();
    kana(s, "きしゃ");
    let u = s.next_candidate();
    let other = u.candidates[2].surface.clone();
    s.choose_candidate(2);
    let back = s.undo_commit().unwrap();
    assert_eq!((&back.composing, back.reading.as_str()), (&other, "きしゃ"));
    s.reset();
    assert_eq!(first(s, "きしゃ"), before, "{other} を学習したまま");
}

/// 選んだことのある候補には印が付き、1件ずつ消せる
#[test]
fn one_learned_word_can_be_forgotten() {
    let Some(f) = open() else { return };
    let s = &f.session;
    let reading = "かんせい";
    for word in ["閑静", "慣性"] {
        for _ in 0..2 {
            kana(s, reading);
            let u = s.next_candidate();
            s.choose_candidate(index(&u, word));
        }
    }
    s.reset();
    kana(s, reading);
    let u = s.next_candidate();
    let at = index(&u, "慣性");
    assert!(u.candidates[at as usize].is_learned);
    s.forget_candidate(at);
    s.reset();
    for converts in [true, false] {
        let mut u = kana(s, reading);
        if converts {
            u = s.next_candidate();
        }
        assert!(!u.candidates[index(&u, "慣性") as usize].is_learned);
        assert!(u.candidates[index(&u, "閑静") as usize].is_learned);
        s.reset();
    }
}
