//! 入力状態機械。未確定文字列、変換、候補、選択を1か所で持つ。

use std::cell::RefCell;
use std::sync::{Arc, Mutex, MutexGuard};

use crate::converter::{CandidateKind, Converter, ConverterKind, Entry, Segment, UserWord};
use crate::detect::{LanguageGuess, guess};
use crate::dictionary::{Dictionary, DictionaryError, to_katakana};
use crate::english;
use crate::forms::{Form, spelling};
use crate::mozc::{Mozc, MozcError};
use crate::romaji::{RomajiResult, RomajiRule, Table, convert, parse};
use crate::supplement::Supplement;
use crate::zenz::{Draft, DraftSegment};

#[cfg(test)]
mod learning_tests;

/// これより長い読みは、予測、学習、自動変換に渡さない。打鍵を待たせないため
const MAX_LIVE_CHARS: usize = 60;
/// 予測がたくさん出ても、ひらがなをこの位置より後ろへは下げない
const HIRAGANA_POSITION: usize = 3;
/// 1つの文節で、文脈に合うかを比べる候補の数
const MAX_COMPARED: usize = 8;

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Candidate {
    pub surface: String,
    pub kind: CandidateKind,
    pub is_pinned: bool,
    pub is_learned: bool,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Phase {
    Typing,
    Live,
    Converting,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct TextRange {
    pub start: u32,
    pub end: u32,
}

/// 変換した文節の、読みと、いま選んでいる表記
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct SegmentView {
    pub reading: String,
    pub surface: String,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct SessionUpdate {
    pub committed: String,
    pub composing: String,
    pub phase: Phase,
    pub focus: Option<TextRange>,
    pub reading: String,
    pub candidates: Vec<Candidate>,
    pub selected: Option<u32>,
    pub language: LanguageGuess,
    pub live_after_ms: Option<u32>,
    pub is_refined: bool,
    pub segments: Vec<SegmentView>,
    pub can_undo_segments: bool,
    pub caret: Option<u32>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct LiveSettings {
    pub enabled: bool,
    pub delay_ms: u32,
    pub min_chars: u32,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Phrase {
    pub reading: String,
    pub text: String,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Pin {
    pub reading: String,
    pub surface: String,
}

pub struct InputSession {
    core: Mutex<Core>,
}

struct Core {
    converter: Box<dyn Converter>,
    supplement: Supplement,
    live: LiveSettings,
    text: Text,
    view: View,
    /// 変換中でないときに候補バーへ出すもの
    offers: Vec<Entry>,
    /// 変換を取りやめた直後は、次に打つまで自動で変換し直さない
    live_held: bool,
    /// 直前の操作が、学習を伴う確定だった
    just_committed: bool,
    /// 直前の操作が確定なら、その前の状態
    before_commit: Option<Before>,
    /// 変換し直しているなら、元の文字列
    origin: Option<String>,
    phrases: Vec<Phrase>,
    pins: Vec<Pin>,
    /// 登録した単語の、読みと表記
    own_words: Vec<(String, String)>,
    /// 操作のたびに増える。写しを取ったときから変わっていないかを見分ける
    generation: u64,
    /// いま打っている分について、文脈から選び直した文節の読みと表記
    refined: Vec<(String, String)>,
    /// 区切りを直す前の表示。新しいものが後ろ
    history: Vec<View>,
    /// 文節を直接選んだ。候補を決めても次の文節へ進まない
    stays: bool,
    /// エンジンが最後に変換したのは、いま見せているものではない
    is_engine_ahead: bool,
    /// 濁点と小文字を省いた読みでも引く
    is_loose: bool,
}

/// 確定する前の状態。候補はエンジンが確定を境に忘れるので、読みと選んでいた表記だけを残す
struct Before {
    text: Text,
    conversion: Option<BeforeConversion>,
}

struct BeforeConversion {
    reading: String,
    /// 文節ごとの読みの文字数と、選んでいた表記
    segments: Vec<(usize, String)>,
    /// 文節を選んでいたなら、その番号
    focus: Option<usize>,
}

/// 未確定文字列は「決まったかな」+「打ったままのローマ字」で持つ。
/// 綴りを残すので、英語と判定したときに元の形へ戻せる。
#[derive(Clone)]
struct Text {
    kana: String,
    ascii: String,
    /// カーソルを途中へ動かしたときの、カーソルより後ろの読み。末尾にあれば空
    after: String,
    table: Arc<Table>,
    /// 登録した単語のうち、英字のもの
    own_english: Arc<[String]>,
    /// 最後に判定した `kana` と `ascii` と、その結果。1打ごとに何度も聞かれるので覚えておく
    judged: RefCell<Option<(String, String, LanguageGuess)>>,
}

enum View {
    Typing,
    /// 読みの先頭からここまでを自動で変換した。続きを打っても、変換し直すまでは残す
    Live(Conversion),
    Converting {
        conversion: Conversion,
        focus: usize,
    },
}

struct Conversion {
    reading: String,
    segments: Vec<Choice>,
    /// 自分で選んだか、もう選び直したので、あとから替えない
    is_settled: bool,
}

struct Choice {
    segment: Segment,
    selected: usize,
    /// 文脈から選び直して、先頭の候補を入れ替えた
    is_refined: bool,
}

impl InputSession {
    #[allow(clippy::new_without_default)]
    pub fn new() -> Self {
        Self::with(Box::new(Dictionary::builtin()))
    }

    pub fn from_json(dictionary_json: String) -> Result<Self, DictionaryError> {
        Ok(Self::with(Box::new(Dictionary::from_json(
            &dictionary_json,
        )?)))
    }

    pub fn with_mozc(library: String, profile_dir: String) -> Result<Self, MozcError> {
        Ok(Self::with(Box::new(Mozc::open(&library, &profile_dir)?)))
    }

    fn with(converter: Box<dyn Converter>) -> Self {
        Self {
            core: Mutex::new(Core {
                converter,
                supplement: Supplement::builtin(),
                live: LiveSettings {
                    enabled: false,
                    delay_ms: 0,
                    min_chars: 1,
                },
                text: Text::new(Table::builtin()),
                view: View::Typing,
                offers: Vec::new(),
                live_held: false,
                just_committed: false,
                before_commit: None,
                origin: None,
                phrases: Vec::new(),
                pins: Vec::new(),
                own_words: Vec::new(),
                generation: 0,
                refined: Vec::new(),
                history: Vec::new(),
                stays: false,
                is_engine_ahead: false,
                is_loose: false,
            }),
        }
    }

    pub fn converter(&self) -> ConverterKind {
        self.lock().converter.kind()
    }

    pub fn input_kana(&self, kana: String) -> SessionUpdate {
        self.lock().edit(|text| {
            text.fold_ascii();
            text.kana.push_str(&kana);
        })
    }

    pub fn input_ascii(&self, ascii: String) -> SessionUpdate {
        self.lock().edit(|text| text.ascii.push_str(&ascii))
    }

    pub fn toggle_modifier(&self) -> SessionUpdate {
        let mut core = self.lock();
        if matches!(core.view, View::Converting { .. }) {
            return core.update(String::new());
        }
        core.edit(|text| {
            text.fold_ascii();
            if let Some(last) = text.kana.pop() {
                text.kana.push(next_modified(last));
            }
        })
    }

    pub fn backspace(&self) -> SessionUpdate {
        let mut core = self.lock();
        if matches!(core.view, View::Converting { .. }) {
            core.back_to_reading();
            return core.update(String::new());
        }
        core.edit(Text::pop)
    }

    pub fn move_caret(&self, by: i32) -> SessionUpdate {
        let mut core = self.lock();
        if !matches!(core.view, View::Converting { .. }) && !core.text.is_english() {
            // 変換した表記の途中には入れないので、読みに戻して見せる
            core.back_to_reading();
            core.text.move_caret(by);
            core.offers = core.build_offers();
        }
        core.update(String::new())
    }

    pub fn next_candidate(&self) -> SessionUpdate {
        let mut core = self.lock();
        core.stays = false;
        match &mut core.view {
            View::Converting { conversion, focus } => {
                conversion.is_settled = true;
                let choice = &mut conversion.segments[*focus];
                choice.selected = (choice.selected + 1) % choice.segment.entries.len();
            }
            _ => core.start_conversion(),
        }
        core.update(String::new())
    }

    pub fn previous_candidate(&self) -> SessionUpdate {
        let mut core = self.lock();
        core.stays = false;
        if let View::Converting { conversion, focus } = &mut core.view {
            conversion.is_settled = true;
            let choice = &mut conversion.segments[*focus];
            let count = choice.segment.entries.len();
            choice.selected = (choice.selected + count - 1) % count;
        }
        core.update(String::new())
    }

    pub fn transliterate(&self, form: Form) -> SessionUpdate {
        let mut core = self.lock();
        core.transliterate(form);
        core.update(String::new())
    }

    pub fn cancel(&self) -> SessionUpdate {
        let mut core = self.lock();
        if !matches!(core.view, View::Typing) && core.origin.is_none() {
            core.back_to_reading();
            return core.update(String::new());
        }
        let origin = core.origin.take().unwrap_or_default();
        core.clear();
        core.just_committed = false;
        core.before_commit = None;
        core.update(origin)
    }

    pub fn focus_segment(&self, forward: bool) -> SessionUpdate {
        let mut core = self.lock();
        if let View::Converting { conversion, focus } = &mut core.view {
            conversion.is_settled = true;
            *focus = if forward {
                (*focus + 1).min(conversion.segments.len() - 1)
            } else {
                focus.saturating_sub(1)
            };
        }
        core.update(String::new())
    }

    pub fn resize_segment(&self, longer: bool) -> SessionUpdate {
        let mut core = self.lock();
        core.resize(longer);
        core.update(String::new())
    }

    pub fn focus_segment_at(&self, index: u32) -> SessionUpdate {
        let mut core = self.lock();
        core.focus_at(index as usize);
        core.update(String::new())
    }

    pub fn move_boundary(&self, index: u32, size: u32) -> SessionUpdate {
        let mut core = self.lock();
        let index = index as usize;
        if let Some(moved) = core.moved(index, size as usize) {
            core.replace(moved, index + 1);
        }
        core.update(String::new())
    }

    pub fn preview_boundary(&self, index: u32, size: u32) -> Vec<SegmentView> {
        let mut core = self.lock();
        let index = index as usize;
        let moved = core.moved(index, size as usize);
        core.is_engine_ahead = true;
        moved.map_or(Vec::new(), |c| views(&c.segments[index..index + 2]))
    }

    pub fn join_segments(&self, index: u32) -> SessionUpdate {
        let mut core = self.lock();
        let index = index as usize;
        let size = |v: &[usize]| Some(vec![v.first()? + v.get(1)?]);
        if let Some(joined) = core.recut(index, 2, size) {
            core.replace(joined, index);
        }
        core.update(String::new())
    }

    pub fn split_segment(&self, index: u32, at: u32) -> SessionUpdate {
        let mut core = self.lock();
        let (index, at) = (index as usize, at as usize);
        let sizes = |v: &[usize]| (0 < at && at < v[0]).then(|| vec![at, v[0] - at]);
        if let Some(split) = core.recut(index, 1, sizes) {
            core.replace(split, index);
        }
        core.update(String::new())
    }

    pub fn undo_segments(&self) -> SessionUpdate {
        let mut core = self.lock();
        if let Some(view) = core.history.pop() {
            core.view = view;
            core.is_engine_ahead = true;
        }
        core.update(String::new())
    }

    pub fn convert_live(&self) -> SessionUpdate {
        let mut core = self.lock();
        if core.wants_live() {
            let reading = core.text.settled();
            core.view = match core.convert(&reading, &[]) {
                Some(segments) => View::Live(core.keep_refined(Conversion::new(reading, segments))),
                None => View::Typing,
            };
            // 変換できなくても、同じ読みで呼び続けない
            core.live_held = true;
        }
        core.update(String::new())
    }

    pub fn draft(&self) -> Option<Arc<Draft>> {
        let core = self.lock();
        let conversion = match &core.view {
            View::Converting { conversion, .. } => conversion,
            // 続きを打っている間は、変換し直すまで待つ
            View::Live(conversion) if core.live_tail().is_some_and(|t| t.is_empty()) => conversion,
            _ => return None,
        };
        if conversion.is_settled || core.text.is_english() {
            return None;
        }
        let segments: Vec<_> = conversion
            .segments
            .iter()
            .map(|c| core.draft_segment(&c.segment))
            .collect();
        segments.iter().any(|s| !s.others.is_empty()).then(|| {
            let reading = conversion.reading.clone();
            Arc::new(Draft::new(core.generation, reading, segments))
        })
    }

    pub fn apply(&self, draft: Arc<Draft>, surfaces: Vec<String>) -> Option<SessionUpdate> {
        let mut core = self.lock();
        if draft.generation != core.generation {
            return None;
        }
        let (View::Live(conversion) | View::Converting { conversion, .. }) = &mut core.view else {
            return None;
        };
        for (choice, surface) in conversion.segments.iter_mut().zip(&surfaces) {
            choice.promote(surface);
        }
        conversion.is_settled = true;
        let chosen = |c: &Choice| (c.segment.reading.clone(), c.entry().surface.clone());
        core.refined = conversion.segments.iter().map(chosen).collect();
        Some(core.update(String::new()))
    }

    pub fn choose_candidate(&self, index: u32) -> SessionUpdate {
        let mut core = self.lock();
        let index = index as usize;
        let stays = core.stays;
        if let View::Converting { conversion, focus } = &mut core.view {
            let last = conversion.segments.len() - 1;
            let choice = &mut conversion.segments[*focus];
            if index >= choice.segment.entries.len() {
                return core.update(String::new());
            }
            choice.selected = index;
            conversion.is_settled = true;
            if stays {
                return core.update(String::new());
            }
            if *focus < last {
                *focus += 1;
                return core.update(String::new());
            }
            let committed = core.finish();
            return core.update(committed);
        }
        let Some(entry) = core.offers.get(index).cloned() else {
            return core.update(String::new());
        };
        core.text.join();
        let reading = core.text.reading();
        let before = core.snapshot();
        // 間違えた綴りの読みは覚えない。綴りのまま選んだなら、間違いではなく知らない英単語
        core.just_committed = match entry.kind {
            CandidateKind::Phrase => false,
            CandidateKind::Raw => true,
            _ => !core.is_mistyped(),
        };
        match entry.id {
            _ if !core.just_committed => core.converter.reset_context(),
            Some(id) => core.converter.commit_prediction(id),
            None => core.teach(&reading, &entry.surface, false),
        }
        core.clear();
        core.before_commit = Some(before);
        core.update(entry.surface)
    }

    pub fn commit(&self) -> SessionUpdate {
        let mut core = self.lock();
        let committed = core.finish();
        core.update(committed)
    }

    pub fn reset(&self) -> SessionUpdate {
        let mut core = self.lock();
        core.clear();
        core.just_committed = false;
        core.before_commit = None;
        core.converter.reset_context();
        core.update(String::new())
    }

    pub fn reconvert(&self, text: String) -> Option<SessionUpdate> {
        let mut core = self.lock();
        if !core.text.raw().is_empty() || !is_short(&text) || text.contains(char::is_control) {
            return None;
        }
        let kana = core.converter.reading_of(&text)?;
        core.just_committed = false;
        core.before_commit = None;
        core.text.kana = kana;
        core.offers = core.build_offers();
        core.start_conversion();
        // 文節が1つなら、いまの表記から選び始める
        if let View::Converting { conversion, .. } = &mut core.view
            && let [only] = conversion.segments.as_mut_slice()
        {
            only.select(&text);
            conversion.is_settled = true;
        }
        core.origin = Some(text);
        Some(core.update(String::new()))
    }

    pub fn reading_of(&self, text: String) -> Option<String> {
        self.lock().converter.reading_of(&text)
    }

    pub fn undo_commit(&self) -> Option<SessionUpdate> {
        let mut core = self.lock();
        let before = core.before_commit.take()?;
        if std::mem::take(&mut core.just_committed) {
            core.converter.undo_learning();
        }
        core.restore(before);
        Some(core.update(String::new()))
    }

    pub fn set_words(&self, words: Vec<UserWord>) -> u32 {
        let mut core = self.lock();
        core.own_words = words
            .iter()
            .map(|w| (w.reading.clone(), w.surface.clone()))
            .collect();
        core.text.own_english = words
            .iter()
            .map(|w| w.surface.clone())
            .filter(|s| s.chars().all(|c| c.is_ascii_graphic()))
            .collect();
        core.text.judged.take();
        core.converter.set_words(&words) as u32
    }

    pub fn set_phrases(&self, phrases: Vec<Phrase>) {
        self.lock().phrases = phrases;
    }

    pub fn set_pins(&self, pins: Vec<Pin>) -> SessionUpdate {
        let mut core = self.lock();
        core.pins = pins;
        core.rebuild(None);
        core.update(String::new())
    }

    pub fn pin_of(&self, index: u32) -> Option<Pin> {
        let core = self.lock();
        let (reading, entries) = core.shown();
        let entry = entries.get(index as usize)?;
        // 定型文は、読みを付けて登録した時点で先頭に出る
        (entry.kind != CandidateKind::Phrase).then(|| Pin {
            reading,
            surface: entry.surface.clone(),
        })
    }

    pub fn forget_candidate(&self, index: u32) -> SessionUpdate {
        let mut core = self.lock();
        core.catch_up();
        let (reading, entries) = core.shown();
        if let Some(entry) = entries.get(index as usize).cloned() {
            core.converter.forget(&reading, &entry.surface);
            core.rebuild(Some(&entry.surface));
        }
        core.update(String::new())
    }

    pub fn suggest_english(&self, word: String) -> Vec<Candidate> {
        candidates(&english::suggest(&word, &self.lock().text.own_english), &[])
    }

    pub fn set_romaji_rules(&self, rules: Vec<RomajiRule>) {
        let mut core = self.lock();
        core.text.table = if rules.is_empty() {
            Table::builtin()
        } else {
            Arc::new(Table::new(&rules))
        };
        core.text.judged.take();
    }

    pub fn set_live(&self, settings: LiveSettings) {
        self.lock().live = settings;
    }

    pub fn set_private(&self, is_private: bool) {
        self.lock().converter.set_private(is_private);
    }

    pub fn set_loose(&self, is_loose: bool) {
        let mut core = self.lock();
        core.is_loose = is_loose;
        core.converter.set_loose(is_loose);
    }

    pub fn undo_learning(&self) -> bool {
        let mut core = self.lock();
        let undo = std::mem::take(&mut core.just_committed);
        if undo {
            core.converter.undo_learning();
        }
        undo
    }

    pub fn save(&self) {
        self.lock().converter.save();
    }

    pub fn clear_learning(&self) {
        let mut core = self.lock();
        core.just_committed = false;
        core.converter.clear_learning();
    }

    fn lock(&self) -> MutexGuard<'_, Core> {
        self.core.lock().unwrap_or_else(|e| e.into_inner())
    }
}

impl Core {
    /// 文字の追加や削除。文節を選んでいたら、先に全体を確定する。
    fn edit(&mut self, f: impl FnOnce(&mut Text)) -> SessionUpdate {
        let committed = if matches!(self.view, View::Converting { .. }) {
            self.finish()
        } else {
            String::new()
        };
        f(&mut self.text);
        // 変換した範囲まで書き換わったら、読みに戻して見せる
        if self.live_tail().is_none() {
            self.view = View::Typing;
        }
        self.live_held = false;
        self.just_committed = false;
        self.before_commit = None;
        self.history.clear();
        self.offers = self.build_offers();
        self.update(committed)
    }

    fn clear(&mut self) {
        self.text.kana.clear();
        self.text.ascii.clear();
        self.text.after.clear();
        self.view = View::Typing;
        self.offers.clear();
        self.live_held = false;
        self.origin = None;
        self.refined.clear();
        self.history.clear();
        self.stays = false;
    }

    /// 変換を取りやめて読みに戻す。すぐ自動でやり直さない
    fn back_to_reading(&mut self) {
        self.view = View::Typing;
        self.live_held = true;
        self.history.clear();
        self.stays = false;
    }

    /// 見えているとおりに確定し、確定した文字列を返す
    fn finish(&mut self) -> String {
        self.text.join();
        let tail = self.live_tail();
        let before = self.snapshot();
        let is_mistyped = self.is_mistyped();
        let committed = match std::mem::replace(&mut self.view, View::Typing) {
            View::Converting { conversion, .. } => {
                let text = conversion.text();
                self.teach_conversion(&conversion);
                text
            }
            View::Live(conversion) if tail.is_some() => {
                self.teach_conversion(&conversion);
                self.text.fold_ascii();
                let tail = self.text.kana[conversion.reading.len()..].to_string();
                if !tail.is_empty() && !is_mistyped {
                    self.teach(&tail, &tail, true);
                }
                conversion.text() + &tail
            }
            _ => {
                let kana = !self.text.is_english();
                self.text.fold_ascii();
                let text = std::mem::take(&mut self.text.kana);
                self.just_committed = kana && !text.is_empty() && !is_mistyped;
                if self.just_committed {
                    self.teach(&text, &text, false);
                }
                text
            }
        };
        if is_mistyped {
            self.converter.reset_context();
        }
        self.clear();
        if !committed.is_empty() {
            self.before_commit = Some(before);
        }
        committed
    }

    fn snapshot(&self) -> Before {
        let conversion = match &self.view {
            View::Typing => None,
            View::Live(conversion) => Some((conversion, None)),
            View::Converting { conversion, focus } => Some((conversion, Some(*focus))),
        };
        let segment = |c: &Choice| {
            let size = c.segment.reading.chars().count();
            (size, c.entry().surface.clone())
        };
        Before {
            text: self.text.clone(),
            conversion: conversion.map(|(conversion, focus)| BeforeConversion {
                reading: conversion.reading.clone(),
                segments: conversion.segments.iter().map(segment).collect(),
                focus,
            }),
        }
    }

    fn restore(&mut self, before: Before) {
        self.text.kana = before.text.kana;
        self.text.ascii = before.text.ascii;
        self.offers = self.build_offers();
        // 戻した表記を直すためなので、次に打つまで自動で変換し直さない
        self.live_held = true;
        self.view = View::Typing;
        let Some(was) = before.conversion else {
            return;
        };
        let (sizes, surfaces): (Vec<_>, Vec<_>) = was.segments.into_iter().unzip();
        let Some(conversion) = self.convert_again(&was.reading, &sizes, &surfaces) else {
            return;
        };
        self.view = match was.focus {
            Some(focus) => View::Converting {
                focus: focus.min(conversion.segments.len() - 1),
                conversion,
            },
            None => View::Live(conversion),
        };
    }

    /// 文節の長さを決めて変換し直し、先頭から `surfaces` の表記を選ぶ
    fn convert_again(
        &mut self,
        reading: &str,
        sizes: &[usize],
        surfaces: &[String],
    ) -> Option<Conversion> {
        let segments = self.convert_fully(reading, &bytes(sizes)?);
        let mut conversion = Conversion::new(reading.to_string(), segments);
        for (choice, surface) in conversion.segments.iter_mut().zip(surfaces) {
            choice.select(surface);
        }
        // 区切りか表記を自分で決めたあとに通る
        conversion.is_settled = true;
        Some(conversion)
    }

    /// 候補の出どころが変わったので、いまの入力のまま候補を作り直す。`gone` は、選び直さない表記
    fn rebuild(&mut self, gone: Option<&str>) {
        let was = self.snapshot().conversion;
        self.refined.clear();
        self.offers = self.build_offers();
        let Some(was) = was else {
            return;
        };
        let Some(focus) = was.focus else {
            // 自動で変換した分は、選んだものではないので、出し直すだけでよい
            self.view = match self.convert(&was.reading, &[]) {
                Some(segments) => View::Live(Conversion::new(was.reading, segments)),
                None => View::Typing,
            };
            return;
        };
        let (sizes, surfaces): (Vec<_>, Vec<_>) = was.segments.into_iter().unzip();
        if self.text.is_english() {
            self.start_conversion();
        } else if let Some(conversion) = self.convert_again(&was.reading, &sizes, &[]) {
            self.view = View::Converting { conversion, focus };
        }
        if let View::Converting { conversion, .. } = &mut self.view {
            for (choice, surface) in conversion.segments.iter_mut().zip(&surfaces) {
                if Some(surface.as_str()) != gone {
                    choice.select(surface);
                }
            }
        }
    }

    /// 候補バーに出しているものと、その読み
    fn shown(&self) -> (String, &[Entry]) {
        match &self.view {
            View::Converting { conversion, focus } => {
                let segment = &conversion.segments[*focus].segment;
                (segment.reading.clone(), &segment.entries)
            }
            _ => (self.text.reading(), &self.offers),
        }
    }

    /// 打ち間違えて、読めない綴りが日本語の中に残っているか。変換し直している文字列に初めからある英字は、間違いではない
    fn is_mistyped(&self) -> bool {
        let letters = |text: &str| text.chars().filter(char::is_ascii_alphabetic).count();
        let original = self.origin.as_deref().map_or(0, letters);
        !self.text.is_english() && letters(&self.text.reading()) > original
    }

    fn teach_conversion(&mut self, conversion: &Conversion) {
        // 間違えた綴りの読みは覚えない
        if self.is_mistyped() {
            return;
        }
        if conversion
            .segments
            .iter()
            .any(|c| c.entry().kind == CandidateKind::Phrase)
        {
            self.just_committed = false;
            self.converter.reset_context();
            return;
        }
        self.just_committed = true;
        let ids = self.engine_ids(conversion);
        match ids {
            Some(ids) => self.converter.commit_conversion(&ids),
            None => self.teach(&conversion.reading, &conversion.text(), false),
        }
    }

    /// エンジンに確定を伝えるための、文節ごとの候補の番号
    fn engine_ids(&mut self, conversion: &Conversion) -> Option<Vec<i32>> {
        if !self.is_engine_ahead {
            return conversion.segments.iter().map(|c| c.entry().id).collect();
        }
        // 番号は最後に変換した結果のものなので、同じ区切りで変換し直して、表記から探す
        let segments = self.convert(&conversion.reading, &bytes(&conversion.sizes())?)?;
        if segments.len() != conversion.segments.len() {
            return None;
        }
        let id = |(segment, choice): (&Segment, &Choice)| {
            let surface = &choice.entry().surface;
            segment.entries.iter().find(|e| e.surface == *surface)?.id
        };
        segments.iter().zip(&conversion.segments).map(id).collect()
    }

    /// エンジンの最後の変換を、いま見せているものにそろえる
    fn catch_up(&mut self) {
        if !self.is_engine_ahead {
            return;
        }
        let (View::Live(conversion) | View::Converting { conversion, .. }) = &self.view else {
            return;
        };
        let reading = conversion.reading.clone();
        if let Some(sizes) = bytes(&conversion.sizes()) {
            self.convert(&reading, &sizes);
            // 番号は変わっているかもしれないので、確定するときにもう一度調べる
            self.is_engine_ahead = true;
        }
    }

    fn teach(&mut self, reading: &str, text: &str, continues: bool) {
        if is_short(reading) {
            self.converter.commit_text(reading, text, continues);
        }
    }

    fn start_conversion(&mut self) {
        self.text.join();
        let reading = self.text.reading();
        if reading.is_empty() {
            return;
        }
        let segments = if self.text.is_english() {
            // 英語は文節に分けず、打ったままの綴りを先頭に出す
            vec![Segment {
                reading: reading.clone(),
                entries: self.offers.clone(),
            }]
        } else {
            self.convert_fully(&reading, &[])
        };
        self.view = View::Converting {
            conversion: self.keep_refined(Conversion::new(reading, segments)),
            focus: 0,
        };
    }

    /// 先頭から、前に選び直したときと同じ文節には、同じ表記を使う。打つたびに表記が行き来しないようにする
    fn keep_refined(&self, mut conversion: Conversion) -> Conversion {
        let mut same = 0;
        for (choice, (reading, surface)) in conversion.segments.iter_mut().zip(&self.refined) {
            if choice.segment.reading != *reading {
                break;
            }
            if !self.is_fixed(&choice.segment) {
                choice.promote(surface);
            }
            same += 1;
        }
        conversion.is_settled = same == conversion.segments.len() && same == self.refined.len();
        conversion
    }

    /// 先頭の候補が、自分で決めて登録したものか
    fn is_fixed(&self, segment: &Segment) -> bool {
        let Some(first) = segment.entries.first() else {
            return true;
        };
        let surface = first.surface.as_str();
        let is_own = |(r, s): &(String, String)| *r == segment.reading && s == surface;
        first.kind == CandidateKind::Phrase
            || self.pinned(&segment.reading).contains(&surface)
            || self.own_words.iter().any(is_own)
    }

    fn draft_segment(&self, segment: &Segment) -> DraftSegment {
        let first = &segment.entries[0];
        let is_kana = segment
            .reading
            .chars()
            .all(|c| matches!(c, 'ぁ'..='ゖ' | 'ー'));
        let is_word = |e: &&Entry| {
            use CandidateKind::{Dictionary, Hiragana, Katakana};
            matches!(e.kind, Dictionary | Hiragana | Katakana)
        };
        let others = if is_kana && !self.is_fixed(segment) {
            let others = segment.entries[1..].iter().filter(is_word);
            let others = others.take(MAX_COMPARED - 1);
            others.map(|e| e.surface.clone()).collect()
        } else {
            Vec::new()
        };
        DraftSegment {
            surface: first.surface.clone(),
            others,
            is_learned: first.is_learned,
        }
    }

    /// 変換エンジンの結果に、自前の候補と固定した候補を加える
    fn convert(&mut self, reading: &str, sizes: &[u8]) -> Option<Vec<Segment>> {
        self.is_engine_ahead = false;
        let mut segments = self.converter.convert(reading, sizes)?;
        if self.is_loose && segments.iter().any(is_guess) {
            segments = self.convert_as_typed(reading, sizes).unwrap_or(segments);
        }
        let is_whole = segments.len() == 1;
        for Segment { reading, entries } in &mut segments {
            self.supplement.add(reading, is_whole, entries);
            self.add_pins(reading, entries);
        }
        Some(segments)
    }

    /// 打っていない濁点や小文字が勝手に付かないよう、区切りと1番目は打ったとおりの読みで決め、
    /// 省いたとみなした語は2番目からに回す
    fn convert_as_typed(&mut self, reading: &str, sizes: &[u8]) -> Option<Vec<Segment>> {
        self.converter.set_loose(false);
        let typed = self.converter.convert(reading, sizes);
        self.converter.set_loose(true);
        let typed = typed?;
        let sizes: Vec<_> = typed.iter().map(|s| s.reading.chars().count()).collect();
        // 確定で使う番号は最後の変換のものなので、省いた読みの語も入る変換をあとにする
        let mut segments = self.converter.convert(reading, &bytes(&sizes)?)?;
        if segments.len() != typed.len() {
            return None;
        }
        for (segment, typed) in segments.iter_mut().zip(typed) {
            let first = typed.entries.into_iter().next()?;
            let entries = &mut segment.entries;
            let first = match entries.iter().position(|e| e.surface == first.surface) {
                Some(at) => entries.remove(at),
                None => Entry { id: None, ..first },
            };
            entries.insert(0, first);
        }
        Some(segments)
    }

    /// 自分で選ぶときの候補。変換できなくても、かなでは確定できるようにする
    fn convert_fully(&mut self, reading: &str, sizes: &[u8]) -> Vec<Segment> {
        let mut segments = self
            .convert(reading, sizes)
            .unwrap_or_else(|| vec![kana_segment(reading)]);
        if let [only] = segments.as_mut_slice() {
            if !self.text.ascii.is_empty() {
                push_new(&mut only.entries, self.text.raw(), CandidateKind::Raw);
            }
            self.add_phrases(reading, &mut only.entries);
            self.add_pins(reading, &mut only.entries);
        }
        segments
    }

    fn resize(&mut self, longer: bool) {
        let View::Converting { conversion, focus } = &self.view else {
            return;
        };
        let focus = *focus;
        let mut sizes: Vec<usize> = conversion.segments[..=focus]
            .iter()
            .map(|c| c.segment.reading.chars().count())
            .collect();
        let total = conversion.reading.chars().count();
        let before: usize = sizes[..focus].iter().sum();
        let size = if longer {
            sizes[focus] + 1
        } else {
            sizes[focus] - 1
        };
        if size == 0 || before + size > total {
            return;
        }
        sizes[focus] = size;
        let reading = conversion.reading.clone();
        let kept: Vec<String> = conversion.segments[..focus]
            .iter()
            .map(|c| c.entry().surface.clone())
            .collect();
        // 前の文節で選んだものは残す
        let Some(conversion) = self.convert_again(&reading, &sizes, &kept) else {
            return;
        };
        let focus = focus.min(conversion.segments.len() - 1);
        let next = View::Converting { conversion, focus };
        self.history.push(std::mem::replace(&mut self.view, next));
    }

    /// 画面に文節として見せているもの。続きを打っている間は、変換し直すまで見せない
    fn segments(&self) -> Option<&Conversion> {
        match &self.view {
            View::Converting { conversion, .. } => Some(conversion),
            View::Live(conversion) if self.live_tail().is_some_and(|t| t.is_empty()) => {
                Some(conversion)
            }
            _ => None,
        }
    }

    fn focus_at(&mut self, index: usize) {
        let Some(shown) = self.segments().and_then(|c| c.segments.get(index)) else {
            return;
        };
        let surface = shown.entry().surface.clone();
        if matches!(&self.view, View::Live(conversion) if conversion.segments.len() == 1) {
            // 1つの文節なら、定型文や打ったままの綴りも選べるように候補を作り直す
            self.start_conversion();
            if let View::Converting { conversion, .. } = &mut self.view
                && let [only] = conversion.segments.as_mut_slice()
            {
                only.select(&surface);
            }
        }
        self.view = match std::mem::replace(&mut self.view, View::Typing) {
            View::Live(mut conversion) | View::Converting { mut conversion, .. } => {
                conversion.is_settled = true;
                View::Converting {
                    focus: index.min(conversion.segments.len() - 1),
                    conversion,
                }
            }
            View::Typing => View::Typing,
        };
        self.stays = true;
    }

    /// `index` 番目から `count` 個の文節を、`sizes` の返す長さに分け直したもの。ほかの文節の表記は残す
    fn recut(
        &mut self,
        index: usize,
        count: usize,
        sizes: impl FnOnce(&[usize]) -> Option<Vec<usize>>,
    ) -> Option<Conversion> {
        // 英語は文節に分けない
        if self.text.is_english() {
            return None;
        }
        let shown = self.segments()?;
        let old = shown.sizes();
        let new = sizes(old.get(index..index + count)?)?;
        let kept: Vec<String> = views(&shown.segments)
            .into_iter()
            .map(|v| v.surface)
            .collect();
        let added = new.len();
        let all = [&old[..index], &new, &old[index + count..]].concat();
        let reading = shown.reading.clone();
        let mut next = self.convert_again(&reading, &all, &kept[..index])?;
        if next.sizes() != all {
            return None;
        }
        let later = next.segments[index + added..].iter_mut();
        for (choice, surface) in later.zip(&kept[index + count..]) {
            choice.select(surface);
        }
        Some(next)
    }

    /// `index` 番目の文節を `size` 文字にし、次の文節との区切りを動かしたもの
    fn moved(&mut self, index: usize, size: usize) -> Option<Conversion> {
        let sizes = |v: &[usize]| {
            let total = v[0] + v[1];
            (0 < size && size < total && size != v[0]).then(|| vec![size, total - size])
        };
        let mut next = self.recut(index, 2, sizes)?;
        let text = |c: &[Choice]| -> String { views(c).into_iter().map(|v| v.surface).collect() };
        let before = text(&self.segments()?.segments[index..index + 2]);
        let pair = &mut next.segments[index..index + 2];
        // 「は着物を」のように、動かしても文字が変わらない候補が先頭に来ることがある。変わる候補を選ぶ
        if text(pair) == before {
            let head = pair[0].entry().surface.clone();
            let changes = |e: &Entry| head.clone() + &e.surface != before;
            pair[1].selected = pair[1]
                .segment
                .entries
                .iter()
                .position(changes)
                .unwrap_or(0);
        }
        Some(next)
    }

    /// 区切りを直したものに替える。元の表示へ戻せるようにしておく
    fn replace(&mut self, conversion: Conversion, focus: usize) {
        let next = View::Converting { conversion, focus };
        self.history.push(std::mem::replace(&mut self.view, next));
        self.stays = true;
    }

    fn transliterate(&mut self, form: Form) {
        self.text.join();
        let reading = self.text.reading();
        let chars = reading.chars().count();
        if chars == 0 {
            return;
        }
        // 変換する前なら、全体を1つの文節にする
        if !matches!(self.view, View::Converting { .. }) {
            let segments = match u8::try_from(chars) {
                Ok(size) => self.convert_fully(&reading, &[size]),
                Err(_) => vec![kana_segment(&reading)],
            };
            let mut conversion = Conversion::new(reading.clone(), segments);
            conversion.is_settled = true;
            for choice in &mut conversion.segments {
                // 打ったままの形から始める
                let typed = choice.segment.reading.clone();
                choice.select(&typed);
            }
            self.view = View::Converting {
                conversion,
                focus: 0,
            };
        }
        let View::Converting { conversion, focus } = &mut self.view else {
            return;
        };
        let size = |c: &Choice| c.segment.reading.chars().count();
        let start = conversion.segments[..*focus].iter().map(size).sum();
        conversion.is_settled = true;
        let choice = &mut conversion.segments[*focus];
        let typed = spelling(
            &self.text.table,
            &self.text.kana,
            &self.text.ascii,
            start,
            size(choice),
        );
        let next = form.apply(&choice.segment.reading, &typed, &choice.entry().surface);
        choice.select(&next);
    }

    /// 自動で変換した範囲の後ろに、読みのまま続いている部分
    fn live_tail(&self) -> Option<String> {
        let View::Live(conversion) = &self.view else {
            return None;
        };
        let text = self.text.unconverted();
        text.strip_prefix(&conversion.reading).map(str::to_string)
    }

    fn wants_live(&self) -> bool {
        let reading = self.text.settled();
        let chars = reading.chars().count();
        self.live.enabled
            && !self.live_held
            && !matches!(self.view, View::Converting { .. })
            && !self.text.is_english()
            && self.text.after.is_empty()
            && (self.live.min_chars.max(1) as usize..=MAX_LIVE_CHARS).contains(&chars)
    }

    fn build_offers(&mut self) -> Vec<Entry> {
        let reading = self.text.reading();
        let mut out = Vec::new();
        if reading.is_empty() {
            return out;
        }
        if self.text.is_english() {
            let raw = self.text.raw();
            out = english::suggest(&raw, &self.text.own_english);
            out.insert(0, Entry::own(raw, CandidateKind::Raw));
            if self.text.unreadable() > 0 {
                self.add_phrases(&reading, &mut out);
                self.add_pins(&reading, &mut out);
                return out;
            }
        }
        if is_short(&reading) {
            for entry in self.converter.predict(&reading) {
                if !has(&out, &entry.surface) {
                    out.push(entry);
                }
            }
        }
        self.supplement.add(&reading, true, &mut out);
        if !has(&out[..out.len().min(HIRAGANA_POSITION + 1)], &reading) {
            out.retain(|e| e.surface != reading);
            let hiragana = Entry::own(reading.clone(), CandidateKind::Hiragana);
            out.insert(out.len().min(HIRAGANA_POSITION), hiragana);
        }
        // 「take」のように、日本語としても英単語としても読める綴りは、英字も見える所に出す。
        // 読めない綴りが混じっているときも、知らない英単語かもしれないので同じ
        let raw = self.text.raw();
        let may_be_english = english::is_word(&raw) || self.text.unreadable() > 0;
        if self.text.kana.is_empty() && raw.len() > 2 && may_be_english && !has(&out, &raw) {
            let at = out.len().min(HIRAGANA_POSITION + 1);
            out.insert(at, Entry::own(raw.clone(), CandidateKind::Raw));
        }
        push_new(&mut out, to_katakana(&reading), CandidateKind::Katakana);
        push_new(&mut out, raw, CandidateKind::Raw);
        self.add_phrases(&reading, &mut out);
        self.add_pins(&reading, &mut out);
        out
    }

    /// 読みが定型文のものと同じなら、登録した順のまま先頭に置く
    fn add_phrases(&self, reading: &str, entries: &mut Vec<Entry>) {
        let raw = self.text.raw();
        let found = self
            .phrases
            .iter()
            .filter(|p| p.reading == reading || p.reading == raw);
        for (at, phrase) in found.enumerate() {
            entries.retain(|e| e.surface != phrase.text);
            let entry = Entry::own(phrase.text.clone(), CandidateKind::Phrase);
            entries.insert(at.min(entries.len()), entry);
        }
    }

    /// 固定した候補を、固定した順のまま先頭に置く。エンジンの候補なら、その番号で確定できるように残す
    fn add_pins(&self, reading: &str, entries: &mut Vec<Entry>) {
        for (at, pin) in self
            .pins
            .iter()
            .filter(|p| p.reading == reading)
            .enumerate()
        {
            let entry = match entries.iter().position(|e| e.surface == pin.surface) {
                Some(i) => entries.remove(i),
                None => Entry::own(pin.surface.clone(), CandidateKind::Dictionary),
            };
            entries.insert(at.min(entries.len()), entry);
        }
    }

    fn pinned(&self, reading: &str) -> Vec<&str> {
        let pins = self.pins.iter().filter(|p| p.reading == reading);
        pins.map(|p| p.surface.as_str()).collect()
    }

    fn update(&mut self, committed: String) -> SessionUpdate {
        self.generation += 1;
        let mut update = SessionUpdate {
            committed,
            composing: self.text.unconverted(),
            phase: Phase::Typing,
            focus: None,
            reading: String::new(),
            candidates: Vec::new(),
            selected: None,
            language: self.text.language(),
            live_after_ms: self.wants_live().then_some(self.live.delay_ms),
            is_refined: false,
            segments: self.segments().map_or(Vec::new(), |c| views(&c.segments)),
            can_undo_segments: !self.history.is_empty(),
            caret: (!self.text.after.is_empty())
                .then(|| self.text.before_caret().encode_utf16().count() as u32),
        };
        let (reading, entries) = self.shown();
        update.candidates = candidates(entries, &self.pinned(&reading));
        match &self.view {
            View::Typing => {}
            View::Live(conversion) => {
                update.phase = Phase::Live;
                update.reading = std::mem::take(&mut update.composing);
                update.composing = conversion.text() + &self.live_tail().unwrap_or_default();
                update.is_refined = conversion.is_refined();
            }
            View::Converting { conversion, focus } => {
                let choice = &conversion.segments[*focus];
                let start = utf16_len(&conversion.segments[..*focus]);
                update.phase = Phase::Converting;
                update.focus = Some(TextRange {
                    start,
                    end: start + utf16_len(std::slice::from_ref(choice)),
                });
                update.reading = conversion.reading.clone();
                update.composing = conversion.text();
                update.selected = Some(choice.selected as u32);
                update.is_refined = conversion.is_refined();
            }
        }
        update
    }
}

impl Conversion {
    fn new(reading: String, segments: Vec<Segment>) -> Self {
        let choice = |segment| Choice {
            segment,
            selected: 0,
            is_refined: false,
        };
        Self {
            reading,
            segments: segments.into_iter().map(choice).collect(),
            is_settled: false,
        }
    }

    fn text(&self) -> String {
        self.segments
            .iter()
            .map(|c| c.entry().surface.as_str())
            .collect()
    }

    /// 文節ごとの読みの文字数
    fn sizes(&self) -> Vec<usize> {
        let size = |c: &Choice| c.segment.reading.chars().count();
        self.segments.iter().map(size).collect()
    }

    fn is_refined(&self) -> bool {
        let is_shown = |c: &Choice| c.is_refined && c.selected == 0;
        self.segments.iter().any(is_shown)
    }
}

impl Choice {
    fn entry(&self) -> &Entry {
        &self.segment.entries[self.selected]
    }

    /// 候補にあれば、先頭に移して選ぶ
    fn promote(&mut self, surface: &str) {
        let entries = &mut self.segment.entries;
        if let Some(at) = entries.iter().position(|e| e.surface == surface) {
            entries[..=at].rotate_right(1);
            self.selected = 0;
            self.is_refined |= at > 0;
        }
    }

    /// 候補になければ足して選ぶ
    fn select(&mut self, surface: &str) {
        let entries = &mut self.segment.entries;
        push_new(entries, surface.to_string(), CandidateKind::Raw);
        self.selected = entries
            .iter()
            .position(|e| e.surface == surface)
            .unwrap_or(0);
    }
}

impl Text {
    fn new(table: Arc<Table>) -> Self {
        Self {
            kana: String::new(),
            ascii: String::new(),
            after: String::new(),
            table,
            own_english: Arc::new([]),
            judged: RefCell::new(None),
        }
    }

    fn guess(&self) -> LanguageGuess {
        // カーソルを動かせるのは、日本語として読めているときだけ
        if !self.after.is_empty() {
            return LanguageGuess::Japanese;
        }
        let mut judged = self.judged.borrow_mut();
        if let Some((kana, ascii, language)) = &*judged
            // 試験なし: 覚えた結果を使うかどうかだけの違いで、答えは同じ。速さのためにある
            && *kana == self.kana
            && *ascii == self.ascii
        {
            return *language;
        }
        let language = guess(&self.table, &self.own_english, &self.kana, &self.ascii);
        *judged = Some((self.kana.clone(), self.ascii.clone(), language));
        language
    }

    /// ローマ字として読めない英字の数
    fn unreadable(&self) -> usize {
        parse(&self.table, &self.ascii).unreadable
    }

    /// 綴りを読む。`finalize` なら、打ちかけの末尾も決める
    fn read(&self, finalize: bool) -> RomajiResult {
        convert(&self.table, &self.ascii, finalize)
    }

    fn is_english(&self) -> bool {
        self.guess() == LanguageGuess::English
    }

    fn language(&self) -> LanguageGuess {
        match self.guess() {
            LanguageGuess::Undecided if !self.kana.is_empty() => LanguageGuess::Japanese,
            g => g,
        }
    }

    fn pop(&mut self) {
        if self.ascii.is_empty() {
            self.kana.pop();
        } else if self.language() == LanguageGuess::Japanese && self.read(false).pending.is_empty()
        {
            self.fold_ascii();
            self.kana.pop();
        } else {
            self.ascii.pop();
        }
        self.reopen();
    }

    /// カーソルのすぐ前に、読めずに残った英字があれば打ちかけに戻し、続きを打てば読めるようにする
    fn reopen(&mut self) {
        if self.ascii.is_empty() {
            let is_letter = |c: char| c.is_ascii_alphabetic();
            let at = self.kana.trim_end_matches(is_letter).len();
            let shown = self.kana.clone();
            self.ascii = self.kana.split_off(at);
            // 変換し直している「sushi」などの英字は、かなに読み替えない
            if self.before_caret() != shown {
                self.kana = shown;
                self.ascii.clear();
            }
        }
    }

    fn fold_ascii(&mut self) {
        let folded = if self.is_english() {
            std::mem::take(&mut self.ascii)
        } else {
            self.read(true).kana
        };
        self.kana.push_str(&folded);
        self.ascii.clear();
    }

    /// カーソルを末尾に戻し、後ろの読みとつなぐ
    fn join(&mut self) {
        if !self.after.is_empty() {
            self.fold_ascii();
            self.kana.push_str(&std::mem::take(&mut self.after));
        }
    }

    /// 読みの中で、カーソルを `by` 文字動かす。端では止まる
    fn move_caret(&mut self, by: i32) {
        self.fold_ascii();
        for _ in 0..by.unsigned_abs() {
            // 試験なし: 0 ならここへ来ないので、0 を含めても同じ
            let moved = if by < 0 {
                self.kana.pop().map(|c| self.after.insert(0, c))
            } else {
                (!self.after.is_empty()).then(|| self.kana.push(self.after.remove(0)))
            };
            if moved.is_none() {
                break;
            }
        }
        self.reopen();
    }

    /// 打ったままの綴り
    fn raw(&self) -> String {
        format!("{}{}{}", self.kana, self.ascii, self.after)
    }

    /// 確定したときのかな読み
    fn reading(&self) -> String {
        self.kana.clone() + &self.read(true).kana + &self.after
    }

    /// カーソルより前の、まだかなにできない末尾を除いた読み
    fn settled(&self) -> String {
        self.kana.clone() + &self.read(false).kana
    }

    fn unconverted(&self) -> String {
        self.before_caret() + &self.after
    }

    /// カーソルより前の、画面に見せている文字
    fn before_caret(&self) -> String {
        if self.is_english() {
            self.kana.clone() + &self.ascii
        } else {
            self.settled() + &self.read(false).pending
        }
    }
}

fn kana_segment(reading: &str) -> Segment {
    let mut entries = Vec::new();
    push_new(&mut entries, reading.to_string(), CandidateKind::Hiragana);
    push_new(&mut entries, to_katakana(reading), CandidateKind::Katakana);
    Segment {
        reading: reading.to_string(),
        entries,
    }
}

fn has(entries: &[Entry], surface: &str) -> bool {
    entries.iter().any(|e| e.surface == surface)
}

/// エンジンの候補にないものを末尾に足す
fn push_new(entries: &mut Vec<Entry>, surface: String, kind: CandidateKind) {
    if !has(entries, &surface) {
        entries.push(Entry::own(surface, kind));
    }
}

fn candidates(entries: &[Entry], pinned: &[&str]) -> Vec<Candidate> {
    let candidate = |e: &Entry| Candidate {
        surface: e.surface.clone(),
        kind: e.kind,
        is_pinned: pinned.contains(&e.surface.as_str()),
        is_learned: e.is_learned,
    };
    entries.iter().map(candidate).collect()
}

fn views(choices: &[Choice]) -> Vec<SegmentView> {
    let view = |c: &Choice| SegmentView {
        reading: c.segment.reading.clone(),
        surface: c.entry().surface.clone(),
    };
    choices.iter().map(view).collect()
}

/// 変換エンジンに渡す文節の長さ
fn bytes(sizes: &[usize]) -> Option<Vec<u8>> {
    sizes.iter().map(|&s| u8::try_from(s).ok()).collect()
}

fn is_short(reading: &str) -> bool {
    reading.chars().nth(MAX_LIVE_CHARS).is_none()
}

fn utf16_len(choices: &[Choice]) -> u32 {
    let len = |c: &Choice| c.entry().surface.encode_utf16().count() as u32;
    choices.iter().map(len).sum()
}

/// 濁点・半濁点・小文字キー。標準的なフリック入力と同じ順に巡回する。
/// 打ったとおりの読みではない語が、1番目に来ている
fn is_guess(segment: &Segment) -> bool {
    let first = segment.entries.first();
    first.is_some_and(|e| e.kind == CandidateKind::Correction)
}

fn next_modified(c: char) -> char {
    const CYCLES: &[&str] = &[
        "かが",
        "きぎ",
        "くぐ",
        "けげ",
        "こご",
        "さざ",
        "しじ",
        "すず",
        "せぜ",
        "そぞ",
        "ただ",
        "ちぢ",
        "つっづ",
        "てで",
        "とど",
        "はばぱ",
        "ひびぴ",
        "ふぶぷ",
        "へべぺ",
        "ほぼぽ",
        "あぁ",
        "いぃ",
        "うぅゔ",
        "えぇ",
        "おぉ",
        "やゃ",
        "ゆゅ",
        "よょ",
        "わゎ",
    ];
    CYCLES
        .iter()
        .find_map(|cycle| {
            let mut it = cycle.chars().cycle();
            cycle.contains(c).then(|| {
                it.find(|&x| x == c);
                it.next().unwrap_or(c)
            })
        })
        .unwrap_or(c)
}

#[cfg(test)]
mod tests {
    use super::*;

    /// 「だいかく」を、省いた読みでも引くなら「大学」、引かないなら「大」「角」と変換する
    #[derive(Default)]
    struct Fake {
        is_loose: bool,
        committed: Arc<Mutex<Vec<i32>>>,
        taught: Arc<Mutex<Vec<String>>>,
        conversions: Arc<Mutex<usize>>,
    }

    fn entry(id: i32, surface: &str, kind: CandidateKind) -> Entry {
        Entry {
            id: Some(id),
            ..Entry::own(surface, kind)
        }
    }

    impl Converter for Fake {
        fn kind(&self) -> ConverterKind {
            ConverterKind::Mozc
        }
        fn convert(&mut self, reading: &str, sizes: &[u8]) -> Option<Vec<Segment>> {
            use CandidateKind::{Correction, Dictionary};
            *self.conversions.lock().unwrap() += 1;
            let segment = |reading: &str, entries| Segment {
                reading: reading.into(),
                entries,
            };
            match reading {
                "だいかく" => {}
                // 省いた読みでも引くと、打ったとおりの語が候補からあふれる
                "かき" => {
                    let entry = match self.is_loose {
                        true => entry(0, "鍵", Correction),
                        false => entry(7, "柿", Dictionary),
                    };
                    return Some(vec![segment(reading, vec![entry])]);
                }
                // 省いた読みでは引かなくても、よくある読み間違いは直して出す
                "ふいんき" => {
                    return Some(vec![segment(reading, vec![entry(0, "雰囲気", Correction)])]);
                }
                _ => return Some(vec![segment(reading, vec![entry(0, "語", Dictionary)])]),
            }
            Some(match (self.is_loose, sizes) {
                (true, []) => vec![segment(reading, vec![entry(0, "大学", Correction)])],
                (true, _) => vec![
                    segment("だい", vec![entry(0, "大", Dictionary)]),
                    segment(
                        "かく",
                        vec![entry(0, "学", Correction), entry(1, "角", Dictionary)],
                    ),
                ],
                (false, _) => vec![
                    segment("だい", vec![entry(0, "大", Dictionary)]),
                    segment("かく", vec![entry(0, "角", Dictionary)]),
                ],
            })
        }
        fn predict(&mut self, _: &str) -> Vec<Entry> {
            Vec::new()
        }
        fn commit_conversion(&mut self, ids: &[i32]) {
            *self.committed.lock().unwrap() = ids.to_vec();
        }
        fn commit_prediction(&mut self, _: i32) {}
        fn commit_text(&mut self, reading: &str, text: &str, _: bool) {
            self.taught
                .lock()
                .unwrap()
                .push(format!("{reading}={text}"));
        }
        fn undo_learning(&mut self) {}
        fn forget(&mut self, _: &str, _: &str) {}
        fn set_words(&mut self, _: &[UserWord]) -> usize {
            0
        }
        fn reading_of(&mut self, _: &str) -> Option<String> {
            None
        }
        fn reset_context(&mut self) {}
        fn set_private(&mut self, _: bool) {}
        fn set_loose(&mut self, is_loose: bool) {
            self.is_loose = is_loose;
        }
        fn save(&mut self) {}
        fn clear_learning(&mut self) {}
    }

    fn convert(s: &InputSession, reading: &str) -> SessionUpdate {
        s.reset();
        for c in reading.chars() {
            s.input_kana(c.into());
        }
        s.next_candidate()
    }

    #[test]
    fn a_word_missing_from_the_loose_candidates_is_learned_by_its_text() {
        let fake = Fake::default();
        let (committed, taught) = (fake.committed.clone(), fake.taught.clone());
        let s = InputSession::with(Box::new(fake));
        s.set_loose(true);
        assert_eq!(convert(&s, "かき").composing, "柿");
        s.commit();
        // 別の変換で付いた番号を渡すと、違う語を学習する
        assert_eq!(*committed.lock().unwrap(), [] as [i32; 0]);
        assert_eq!(*taught.lock().unwrap(), ["かき=柿"]);
    }

    #[test]
    fn converts_again_only_when_a_guess_comes_first() {
        let fake = Fake::default();
        let conversions = fake.conversions.clone();
        let s = InputSession::with(Box::new(fake));
        let count = |reading: &str| {
            let before = *conversions.lock().unwrap();
            convert(&s, reading);
            *conversions.lock().unwrap() - before
        };
        assert_eq!((count("ふいんき"), count("ことば")), (1, 1));
        // 設定を入れていないのに、省いた読みで引き始めない
        assert_eq!(convert(&s, "かき").composing, "柿");
        s.set_loose(true);
        assert_eq!((count("だいかく"), count("ことば")), (3, 1));
    }

    #[test]
    fn never_adds_marks_that_were_not_typed() {
        let fake = Fake::default();
        let committed = fake.committed.clone();
        let s = InputSession::with(Box::new(fake));
        s.set_loose(true);
        s.set_live(LiveSettings {
            enabled: true,
            delay_ms: 250,
            min_chars: 3,
        });
        s.input_kana("た".into());
        s.toggle_modifier();
        for c in ["い", "か", "く"] {
            s.input_kana(c.into());
        }
        assert_eq!(s.convert_live().composing, "大角", "自動変換");
        assert_eq!(s.next_candidate().composing, "大角", "変換キー");
        let u = s.focus_segment(true);
        assert_eq!(u.candidates[1].surface, "学", "省いたとみなした語も選べる");
        assert_eq!(s.commit().committed, "大角");
        assert_eq!(*committed.lock().unwrap(), [0, 1], "選んだ語を学習する");
    }
}
