//! 文脈に合わせた選び直し。仕様書 4章の、遅延を起こさないことと、打っている人の選択を優先することを先に決めておく。
//!
//! 何に選び直すかは Zenz の仕事(src/zenz.rs)なので、ここでは決まった答えを渡す。

use std::sync::Arc;

use kanae_core::{Draft, InputSession, LiveSettings, Phase, Pin, SessionUpdate, UserWord};

const DICT: &str = r#"{"entries":[
  {"reading":"くすりが","surfaces":["薬が"]},
  {"reading":"きく","surfaces":["聞く","効く","菊"]},
  {"reading":"きょう","surfaces":["今日","京"]}
]}"#;

fn session() -> InputSession {
    let s = InputSession::from_json(DICT.into()).unwrap();
    s.set_live(LiveSettings {
        enabled: true,
        delay_ms: 250,
        min_chars: 3,
    });
    s
}
fn kana(s: &InputSession, t: &str) -> SessionUpdate {
    t.chars().map(|c| s.input_kana(c.into())).last().unwrap()
}
fn apply(s: &InputSession, draft: Arc<Draft>, surfaces: &[&str]) -> Option<SessionUpdate> {
    s.apply(draft, surfaces.iter().map(|s| s.to_string()).collect())
}
/// 「くすりがきく」を打って待ち、「薬が効く」に選び直したところ
fn refined(s: &InputSession) -> SessionUpdate {
    kana(s, "くすりがきく");
    assert_eq!(s.convert_live().composing, "薬が聞く");
    apply(s, s.draft().unwrap(), &["薬が", "効く"]).unwrap()
}

#[test]
fn a_live_conversion_is_replaced_in_place() {
    let s = session();
    let u = refined(&s);
    assert_eq!((u.composing.as_str(), u.phase), ("薬が効く", Phase::Live));
    assert!(u.is_refined);
    // 同じものを、もう一度は選び直さない
    assert!(s.draft().is_none());
    assert_eq!(s.commit().committed, "薬が効く");
}

#[test]
fn an_answer_that_comes_too_late_is_dropped() {
    let s = session();
    kana(&s, "くすりがきく");
    assert!(s.draft().is_none(), "変換する前は、直すものがない");
    s.convert_live();
    let draft = s.draft().unwrap();
    kana(&s, "よ");
    assert!(apply(&s, draft.clone(), &["薬が", "効く"]).is_none());
    s.commit();
    assert!(apply(&s, draft, &["薬が", "効く"]).is_none());
}

#[test]
fn the_choice_stays_while_typing_on_and_converting() {
    let s = session();
    refined(&s);
    // 続きを打っても、前の表記に戻らない
    kana(&s, "きょう");
    assert_eq!(s.convert_live().composing, "薬が効く今日");
    // 増えた分は、まだ見ていない
    assert!(s.draft().is_some());
    // 変換しても、同じ表記から始まる。もとの表記は次の候補に残る
    let u = s.next_candidate();
    assert_eq!(
        (u.composing.as_str(), u.phase),
        ("薬が効く今日", Phase::Converting)
    );
    let u = s.focus_segment(true);
    let surfaces: Vec<_> = u.candidates.iter().map(|c| c.surface.as_str()).collect();
    assert_eq!(surfaces[..3], ["効く", "聞く", "菊"]);
    // もとの表記に戻せば、選び直したものではなくなる
    assert!(u.is_refined);
    assert!(!s.next_candidate().is_refined);
    // 次に打つ分には持ち越さない
    s.commit();
    kana(&s, "きく");
    assert_eq!(s.next_candidate().composing, "聞く");
}

#[test]
fn a_choice_made_by_hand_is_never_changed() {
    let touch: [fn(&InputSession); 4] = [
        |s| drop(s.next_candidate()),
        |s| drop(s.previous_candidate()),
        |s| drop(s.focus_segment(true)),
        |s| drop(s.resize_segment(false)),
    ];
    for (i, touch) in touch.iter().enumerate() {
        let s = session();
        kana(&s, "きくきょう");
        s.next_candidate();
        assert!(s.draft().is_some());
        touch(&s);
        assert!(s.draft().is_none(), "{i}");
    }
}

#[test]
fn nothing_to_choose_from_means_no_draft() {
    let s = session();
    // 固定した候補と登録した単語は、替えない
    s.set_pins(vec![Pin {
        reading: "きく".into(),
        surface: "菊".into(),
    }]);
    s.set_words(vec![UserWord {
        reading: "きょう".into(),
        surface: "経".into(),
        pos: "名詞".into(),
    }]);
    for (reading, surface) in [("きく", "菊"), ("きょう", "経")] {
        kana(&s, reading);
        assert_eq!(s.next_candidate().composing, surface);
        assert!(s.draft().is_none(), "{reading}");
        s.reset();
    }
}
