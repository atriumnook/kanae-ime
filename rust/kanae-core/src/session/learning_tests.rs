//! 変換エンジンに、何を学習させ、いつ文脈を切るか。画面からは見えないので、エンジンのまねに記録して見る。

use super::*;

/// 頼まれたことを書き留める。変換は、読みをそのまま1つの文節で返す
#[derive(Clone, Default)]
struct Spy(Arc<Mutex<Vec<String>>>);

impl Spy {
    fn note(&self, what: String) {
        self.0.lock().unwrap().push(what);
    }

    fn notes(&self) -> Vec<String> {
        std::mem::take(&mut self.0.lock().unwrap())
    }
}

impl Converter for Spy {
    fn kind(&self) -> ConverterKind {
        ConverterKind::Builtin
    }
    fn convert(&mut self, reading: &str, _: &[u8]) -> Option<Vec<Segment>> {
        Some(vec![kana_segment(reading)])
    }
    fn commit_text(&mut self, reading: &str, _: &str, continues: bool) {
        self.note(format!("{reading} 続き={continues}"));
    }
    fn reset_context(&mut self) {
        self.note("文脈を切る".into());
    }
    fn commit_conversion(&mut self, _: &[i32]) {
        self.note("候補の番号で確定".into());
    }
    fn commit_prediction(&mut self, _: i32) {
        self.note("予測の番号で確定".into());
    }
    fn predict(&mut self, _: &str) -> Vec<Entry> {
        Vec::new()
    }
    fn set_words(&mut self, _: &[UserWord]) -> usize {
        0
    }
    fn reading_of(&mut self, _: &str) -> Option<String> {
        None
    }
    fn undo_learning(&mut self) {}
    fn forget(&mut self, _: &str, _: &str) {}
    fn set_private(&mut self, _: bool) {}
    fn set_loose(&mut self, _: bool) {}
    fn save(&mut self) {}
    fn clear_learning(&mut self) {}
}

/// `_` で手を止めながら打って確定し、エンジンに伝えたことを返す
fn notes_after(keys: &str) -> Vec<String> {
    let spy = Spy::default();
    let session = InputSession::with(Box::new(spy.clone()));
    session.set_live(LiveSettings {
        enabled: true,
        delay_ms: 250,
        min_chars: 1,
    });
    for key in keys.chars() {
        match key {
            '_' => session.convert_live(),
            ' ' => session.next_candidate(),
            _ => session.input_ascii(key.into()),
        };
    }
    session.commit();
    spy.notes()
}

#[test]
fn a_conversion_and_what_follows_are_learned_as_one() {
    assert_eq!(notes_after("kyouha"), ["きょうは 続き=false"]);
    assert_eq!(notes_after("kyouha_"), ["きょうは 続き=false"]);
    assert_eq!(
        notes_after("kyouha_hon"),
        ["きょうは 続き=false", "ほん 続き=true"]
    );
}

/// 打ち間違いが残っていたら、どの部分も覚えず、次の文ともつなげない
#[test]
fn nothing_is_learned_from_a_typo_and_the_context_is_cut() {
    for keys in [
        "kyouhaiitenkdesu",
        "kyouhaiitenkdesu_",
        "kyouhaiitenkdesu ",
        "kyouhaiitenkdesu_ne",
        "kyouha_iitenkdesu",
    ] {
        assert_eq!(notes_after(keys), ["文脈を切る"], "{keys}");
    }
}
