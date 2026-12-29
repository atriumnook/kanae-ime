//! 遅延付きライブ変換。仕様書 4章・7章に従い、代表的な入力と、画面に出る文字を先に決めておく。
//!
//! 「待つ」は、次の打鍵がないまま待機時間が過ぎたこと。

use kanae_core::{InputSession, LiveSettings, Phase, SessionUpdate};

const DICT: &str = r#"{"entries":[
  {"reading":"きょう","surfaces":["今日","京"]},
  {"reading":"きょうと","surfaces":["京都"]},
  {"reading":"てんき","surfaces":["天気","転機"]},
  {"reading":"こん","surfaces":["今"]},
  {"reading":"こんき","surfaces":["今期"]}
]}"#;

const LIVE: LiveSettings = LiveSettings {
    enabled: true,
    delay_ms: 250,
    min_chars: 3,
};

fn session() -> InputSession {
    let s = InputSession::from_json(DICT.into()).unwrap();
    s.set_live(LIVE);
    s
}

/// 画面側のまね。`_` は待つ。待機を頼まれていなければ、待っても何も起きない
fn play(s: &InputSession, keys: &str) -> SessionUpdate {
    let mut last = s.commit();
    for c in keys.chars() {
        last = match c {
            '_' if last.live_after_ms.is_some() => s.convert_live(),
            '_' => last,
            '<' => s.backspace(),
            ' ' => s.next_candidate(),
            c if c.is_ascii() => s.input_ascii(c.into()),
            c => s.input_kana(c.into()),
        };
    }
    last
}

#[test]
fn table_of_inputs_and_what_the_screen_shows() {
    use Phase::{Converting, Live, Typing};
    for (keys, composing, reading, phase) in [
        // 待つまでは読みのまま
        ("きょうは", "きょうは", "", Typing),
        ("きょうは_", "今日は", "きょうは", Live),
        // 短い読みは、待っても変えない
        ("きょ_", "きょ", "", Typing),
        // 続きを打っても、変換した所は読みに戻さず、後ろに続ける
        ("きょうは_てん", "今日はてん", "きょうはてん", Live),
        ("きょうは_てんき_", "今日は天気", "きょうはてんき", Live),
        // 続きで区切りが変わったら、次に待ったときに直る
        ("きょう_と", "今日と", "きょうと", Live),
        ("きょう_と_", "京都", "きょうと", Live),
        // 続きを消すだけなら、変換した所は残る
        ("きょうは_て<", "今日は", "きょうは", Live),
        // 変換した所まで消したら、何を消したか分かるように読みへ戻す
        ("きょうは_<", "きょう", "", Typing),
        ("きょうは_<_", "今日", "きょう", Live),
        // ローマ字: 打ちかけの子音は、かなに決めつけない
        ("kyouha_", "今日は", "きょうは", Live),
        ("kyouhat_", "今日はt", "きょうはt", Live),
        ("kyoukon_", "今日こn", "きょうこn", Live),
        ("kyoukonki_", "今日今期", "きょうこんき", Live),
        // ローマ字: 打ち間違いで読めない綴りがあっても、前後は変換する
        (
            "kyouhaiitenkdesu_",
            "今日はいいてんkです",
            "きょうはいいてんkです",
            Live,
        ),
        // 英語は変換しない
        ("Kotlin_", "Kotlin", "", Typing),
        // 空白キーは、見えている変換のまま文節を選べる状態に入る
        ("きょうは_ ", "今日は", "きょうは", Converting),
        // 変換を取りやめたら、次に打つまで勝手に変換し直さない
        ("きょうは <_", "きょうは", "", Typing),
        ("きょうは <て_", "今日はて", "きょうはて", Live),
    ] {
        let u = play(&session(), keys);
        assert_eq!(
            (u.composing.as_str(), u.reading.as_str(), u.phase),
            (composing, reading, phase),
            "{keys:?}"
        );
    }
}

#[test]
fn enter_commits_exactly_what_is_shown() {
    for (keys, committed) in [
        ("きょうは_", "今日は"),
        ("きょうは_てん", "今日はてん"),
        ("きょうはてん", "きょうはてん"),
        ("kyouhahon", "きょうはほん"),
        ("kyouha_hon", "今日はほん"),
    ] {
        let s = session();
        play(&s, keys);
        let u = s.commit();
        assert_eq!(
            (u.committed.as_str(), u.composing.as_str()),
            (committed, ""),
            "{keys:?}"
        );
    }
}

#[test]
fn asks_to_wait_only_when_there_is_something_to_convert() {
    let s = session();
    assert_eq!(play(&s, "きょ").live_after_ms, None);
    assert_eq!(s.input_kana("う".into()).live_after_ms, Some(250));
    assert_eq!(s.convert_live().live_after_ms, None);
    assert_eq!(s.next_candidate().live_after_ms, None);
}

#[test]
fn nothing_converts_by_itself_when_switched_off() {
    let s = InputSession::from_json(DICT.into()).unwrap();
    assert_eq!(play(&s, "きょうは_").composing, "きょうは");
    // 切ってあれば、呼ばれても変えない
    assert_eq!(s.convert_live().composing, "きょうは");
}

/// 長く打ち続けても、変換済みの所は残り、打った分は後ろに増える
#[test]
fn very_long_input_stops_converting_but_keeps_everything() {
    let s = session();
    play(&s, "きょうは_");
    let u = play_on(&s, &"あ".repeat(200));
    assert_eq!(u.live_after_ms, None);
    assert_eq!(u.composing, format!("今日は{}", "あ".repeat(200)));
    assert_eq!(s.commit().committed, format!("今日は{}", "あ".repeat(200)));
}
fn play_on(s: &InputSession, text: &str) -> SessionUpdate {
    text.chars().map(|c| s.input_kana(c.into())).last().unwrap()
}

/// 候補をタップしたときは、自動で変換した分ではなく、選んだ語だけを確定する
#[test]
fn tapping_a_candidate_replaces_the_live_text() {
    let s = session();
    let u = play(&s, "きょうと_");
    let i = u
        .candidates
        .iter()
        .position(|c| c.surface == "キョウト")
        .unwrap();
    let u = s.choose_candidate(i as u32);
    assert_eq!(
        (u.committed.as_str(), u.composing.as_str()),
        ("キョウト", "")
    );
}
