//! 見えている文節を、つなぐ、動かす、分ける、元に戻す。

use kanae_core::{InputSession, LiveSettings, Phase, SegmentView, SessionUpdate};

const DICT: &str = r#"{"entries":[
  {"reading":"きょう","surfaces":["今日","京"]},
  {"reading":"きょうと","surfaces":["京都"]},
  {"reading":"と","surfaces":["戸"]}
]}"#;

/// 「きょうはきょうと」を自動で変換したところ
fn live() -> InputSession {
    let s = InputSession::from_json(DICT.into()).unwrap();
    s.set_live(LiveSettings {
        enabled: true,
        delay_ms: 0,
        min_chars: 1,
    });
    kana(&s, "きょうはきょうと");
    assert_eq!(cut(&s.convert_live()), "今日|は|京都");
    s
}
fn kana(s: &InputSession, t: &str) -> SessionUpdate {
    t.chars().map(|c| s.input_kana(c.into())).last().unwrap()
}
fn joined(segments: &[SegmentView]) -> String {
    let surfaces: Vec<_> = segments.iter().map(|s| s.surface.as_str()).collect();
    surfaces.join("|")
}
/// 文節の表記。未確定文字列と必ず同じ
fn cut(u: &SessionUpdate) -> String {
    let text: String = u.segments.iter().map(|s| s.surface.as_str()).collect();
    assert_eq!(text, u.composing);
    joined(&u.segments)
}
fn focused(u: &SessionUpdate) -> String {
    let r = u.focus.unwrap();
    let units: Vec<u16> = u.composing.encode_utf16().collect();
    String::from_utf16(&units[r.start as usize..r.end as usize]).unwrap()
}

#[test]
fn segments_are_shown_only_while_everything_is_converted() {
    let s = live();
    let u = s.commit();
    assert_eq!((u.committed.as_str(), u.segments.len()), ("今日は京都", 0));
    kana(&s, "きょう");
    assert_eq!(s.convert_live().segments[0].reading, "きょう");
    assert!(s.input_kana("は".into()).segments.is_empty());
    assert_eq!(cut(&s.convert_live()), "今日|は");
}

#[test]
fn a_tapped_segment_stays_until_it_is_committed() {
    let s = live();
    let u = s.focus_segment_at(2);
    assert_eq!((u.phase, focused(&u).as_str()), (Phase::Converting, "京都"));
    let u = s.focus_segment_at(0);
    assert_eq!(u.candidates[1].surface, "京");
    let u = s.choose_candidate(1);
    assert_eq!(
        (cut(&u).as_str(), focused(&u).as_str()),
        ("京|は|京都", "京")
    );
    // 最後の文節でも、選んだだけでは確定しない
    s.focus_segment_at(2);
    assert_eq!(cut(&s.choose_candidate(1)), "京|は|きょうと");
    // 変換キーに戻ると、選ぶたびに次へ進む
    s.focus_segment_at(1);
    s.next_candidate();
    assert_eq!(focused(&s.choose_candidate(0)), "きょうと");
    assert_eq!(s.choose_candidate(0).committed, "京は京都");
}

#[test]
fn joining_moving_and_splitting_keep_the_other_segments() {
    let s = live();
    s.focus_segment_at(0);
    s.choose_candidate(1);
    let u = s.join_segments(1);
    assert_eq!(
        (cut(&u).as_str(), focused(&u).as_str()),
        ("京|はきょうと", "はきょうと")
    );
    let u = s.split_segment(1, 1);
    assert_eq!(
        (cut(&u).as_str(), focused(&u).as_str()),
        ("京|は|京都", "は")
    );
    let u = s.split_segment(2, 3);
    assert_eq!(cut(&u), "京|は|今日|戸");
    // 左の文節を選び直していても、右の区切りを動かしたら残る
    let u = s.move_boundary(2, 2);
    assert_eq!(
        (cut(&u).as_str(), focused(&u).as_str()),
        ("京|は|きょ|うと", "うと")
    );
    assert_eq!(s.commit().committed, "京はきょうと");
}

#[test]
fn a_preview_changes_nothing() {
    let s = live();
    let before = s.focus_segment_at(0);
    assert_eq!(joined(&s.preview_boundary(0, 2)), "きょ|うは");
    assert_eq!(joined(&s.preview_boundary(1, 4)), "はきょう|戸");
    assert_eq!(s.focus_segment_at(0), before);
}

#[test]
fn what_cannot_be_done_is_ignored() {
    let s = live();
    let before = s.focus_segment_at(0);
    for (index, size) in [(0, 0), (0, 3), (0, 4), (1, 5), (2, 1), (9, 1)] {
        assert_eq!(s.move_boundary(index, size), before, "{index} {size}");
        assert!(s.preview_boundary(index, size).is_empty());
    }
    assert_eq!(s.join_segments(2), before);
    for (index, at) in [(0, 0), (0, 3), (3, 1)] {
        assert_eq!(s.split_segment(index, at), before);
    }
    s.commit();
    let typing = kana(&s, "きょう");
    assert_eq!(s.focus_segment_at(0), typing);
    assert_eq!(s.join_segments(0), typing);
    assert_eq!(s.undo_segments(), typing);
}

#[test]
fn each_change_can_be_undone_one_by_one() {
    let s = live();
    assert!(s.join_segments(0).can_undo_segments);
    s.move_boundary(0, 2);
    let u = s.undo_segments();
    assert_eq!(cut(&u), "きょうは|京都");
    let u = s.undo_segments();
    assert_eq!((cut(&u).as_str(), u.phase), ("今日|は|京都", Phase::Live));
    assert!(!u.can_undo_segments);
    // 続きを打つか、確定するか、読みに戻すと、もう戻せない
    s.join_segments(0);
    let u = s.input_kana("と".into());
    assert_eq!(
        (u.committed.as_str(), u.can_undo_segments),
        ("きょうは京都", false)
    );
    s.reset();
    kana(&s, "きょうはきょうと");
    s.convert_live();
    s.join_segments(0);
    let u = s.backspace();
    assert_eq!(
        (u.composing.as_str(), u.can_undo_segments),
        ("きょうはきょうと", false)
    );
}

#[test]
fn english_is_not_cut() {
    let s = live();
    s.reset();
    for c in "github".chars() {
        s.input_ascii(c.into());
    }
    let u = s.next_candidate();
    assert_eq!(cut(&u), "github");
    assert_eq!(s.split_segment(0, 2).segments, u.segments);
}
