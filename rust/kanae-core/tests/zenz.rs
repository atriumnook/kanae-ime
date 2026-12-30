//! 本物の言語モデルとつないだ試験。
//!
//! `native/zenz-bridge/build.sh linux` で作った .so とモデルの場所を、KANAE_ZENZ_LIBRARY と KANAE_ZENZ_MODEL に入れて動かす。
//! なければ何も確かめずに通る。CI では KANAE_TEST_EVERYTHING を入れて、なければ落とす。
//! どの表記を選ぶかはモデルしだいなので、どのモデルでも守ることだけを確かめる。
//! 変換の正しさは examples/conversion_eval.rs で測る。

use std::sync::Arc;
use std::time::{Duration, Instant};

use kanae_core::{Draft, InputSession, Zenz};

const DICT: &str = r#"{"entries":[
  {"reading":"くすりが","surfaces":["薬が","クスリが"]},
  {"reading":"きく","surfaces":["聞く","効く","菊"]}
]}"#;

fn open() -> Option<Zenz> {
    let variable = |name| std::env::var(name).ok();
    let (Some(library), Some(model)) =
        (variable("KANAE_ZENZ_LIBRARY"), variable("KANAE_ZENZ_MODEL"))
    else {
        let required = std::env::var_os("KANAE_TEST_EVERYTHING").is_some();
        assert!(!required, "KANAE_ZENZ_LIBRARY か KANAE_ZENZ_MODEL がない");
        eprintln!("KANAE_ZENZ_LIBRARY か KANAE_ZENZ_MODEL がないので飛ばす");
        return None;
    };
    Some(Zenz::new(library.clone(), library, model).unwrap())
}

fn draft() -> (InputSession, Arc<Draft>) {
    let s = InputSession::from_json(DICT.into()).unwrap();
    for c in "くすりがきく".chars() {
        s.input_kana(c.into());
    }
    assert_eq!(s.next_candidate().composing, "薬が聞く");
    let draft = s.draft().unwrap();
    (s, draft)
}

#[test]
fn picks_from_the_candidates_and_always_the_same_way() {
    let Some(zenz) = open() else { return };
    let (s, draft) = draft();
    let refine = || zenz.refine(draft.clone(), "熱があるときは、この".into(), 60_000);
    let surfaces = refine();
    let allowed = [
        &["薬が", "クスリが", "くすりが"][..],
        &["聞く", "効く", "菊", "きく", "キク"],
    ];
    assert_eq!(surfaces.len(), 2);
    for (surface, allowed) in surfaces.iter().zip(allowed) {
        assert!(allowed.contains(&surface.as_str()), "{surface}");
    }
    assert_eq!(refine(), surfaces);
    assert_eq!(
        s.apply(draft, surfaces.clone()).unwrap().composing,
        surfaces.concat()
    );
}

#[test]
fn stops_when_told_or_out_of_time() {
    let Some(zenz) = open() else { return };
    let (_, draft) = draft();
    // 間に合わなければ、変換エンジンの選んだままにする
    assert_eq!(
        zenz.refine(draft.clone(), String::new(), 0),
        ["薬が", "聞く"]
    );
    draft.stop();
    let start = Instant::now();
    assert_eq!(zenz.refine(draft, String::new(), 60_000), ["薬が", "聞く"]);
    assert!(start.elapsed() < Duration::from_secs(1));
}
