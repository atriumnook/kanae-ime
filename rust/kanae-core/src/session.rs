//! 入力状態機械。未確定文字列、候補、選択を1か所で持つ。

use std::sync::{Mutex, MutexGuard};

use crate::detect::{LanguageGuess, guess};
use crate::dictionary::{Candidate, CandidateKind, Dictionary, DictionaryError, to_katakana};
use crate::romaji::{convert_romaji, parse};

const MAX_PREDICTIONS: usize = 8;

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct SessionUpdate {
    pub committed: String,
    pub composing: String,
    pub candidates: Vec<Candidate>,
    pub selected: Option<u32>,
    pub language: LanguageGuess,
}

pub struct InputSession {
    dictionary: Dictionary,
    state: Mutex<State>,
}

/// 未確定文字列は「決まったかな」+「打ったままのローマ字」で持つ。
/// 綴りを残すので、英語と判定したときに元の形へ戻せる。
#[derive(Default)]
struct State {
    kana: String,
    ascii: String,
    candidates: Vec<Candidate>,
    selected: Option<usize>,
}

impl InputSession {
    #[allow(clippy::new_without_default)]
    pub fn new() -> Self {
        Self {
            dictionary: Dictionary::builtin(),
            state: Mutex::default(),
        }
    }

    pub fn from_json(dictionary_json: String) -> Result<Self, DictionaryError> {
        Ok(Self {
            dictionary: Dictionary::from_json(&dictionary_json)?,
            state: Mutex::default(),
        })
    }

    pub fn input_kana(&self, kana: String) -> SessionUpdate {
        self.edit(|s| {
            s.fold_ascii();
            s.kana.push_str(&kana);
        })
    }

    pub fn input_ascii(&self, text: String) -> SessionUpdate {
        self.edit(|s| s.ascii.push_str(&text))
    }

    pub fn toggle_modifier(&self) -> SessionUpdate {
        let mut s = self.lock();
        if s.selected.is_none() {
            s.fold_ascii();
            if let Some(last) = s.kana.pop() {
                s.kana.push(next_modified(last));
            }
            s.candidates = s.build_candidates(&self.dictionary);
        }
        s.update(String::new())
    }

    pub fn backspace(&self) -> SessionUpdate {
        let mut s = self.lock();
        if s.selected.take().is_none() {
            if s.ascii.is_empty() {
                s.kana.pop();
            } else if s.language() == LanguageGuess::Japanese
                && convert_romaji(s.ascii.clone(), false).pending.is_empty()
            {
                s.fold_ascii();
                s.kana.pop();
            } else {
                s.ascii.pop();
            }
            s.candidates = s.build_candidates(&self.dictionary);
        }
        s.update(String::new())
    }

    pub fn next_candidate(&self) -> SessionUpdate {
        let mut s = self.lock();
        let n = s.candidates.len();
        if n > 0 {
            s.selected = Some(s.selected.map_or(0, |i| (i + 1) % n));
        }
        s.update(String::new())
    }

    pub fn commit_candidate(&self, index: u32) -> SessionUpdate {
        let mut s = self.lock();
        let Some(c) = s.candidates.get(index as usize) else {
            return s.update(String::new());
        };
        let committed = c.surface.clone();
        *s = State::default();
        s.update(committed)
    }

    pub fn commit(&self) -> SessionUpdate {
        let mut s = self.lock();
        let committed = s.take_committed();
        s.update(committed)
    }

    pub fn reset(&self) -> SessionUpdate {
        let mut s = self.lock();
        *s = State::default();
        s.update(String::new())
    }

    /// 文字の追加。候補を選んでいたら、先にそれを確定する。
    fn edit(&self, f: impl FnOnce(&mut State)) -> SessionUpdate {
        let mut s = self.lock();
        let committed = if s.selected.is_some() {
            s.take_committed()
        } else {
            String::new()
        };
        f(&mut s);
        s.candidates = s.build_candidates(&self.dictionary);
        s.update(committed)
    }

    fn lock(&self) -> MutexGuard<'_, State> {
        self.state.lock().unwrap_or_else(|e| e.into_inner())
    }
}

impl State {
    fn language(&self) -> LanguageGuess {
        match guess(&self.ascii) {
            LanguageGuess::Undecided if !self.kana.is_empty() => LanguageGuess::Japanese,
            g => g,
        }
    }

    fn fold_ascii(&mut self) {
        let ascii = std::mem::take(&mut self.ascii);
        if guess(&ascii) == LanguageGuess::English {
            self.kana.push_str(&ascii);
        } else {
            self.kana.push_str(&convert_romaji(ascii, true).kana);
        }
    }

    /// 確定したときのかな読み
    fn reading(&self) -> String {
        format!(
            "{}{}",
            self.kana,
            convert_romaji(self.ascii.clone(), true).kana
        )
    }

    fn unconverted(&self) -> String {
        if guess(&self.ascii) == LanguageGuess::English {
            format!("{}{}", self.kana, self.ascii)
        } else {
            let r = convert_romaji(self.ascii.clone(), false);
            format!("{}{}{}", self.kana, r.kana, r.pending)
        }
    }

    fn take_committed(&mut self) -> String {
        let committed = match self.selected {
            Some(i) => self.candidates[i].surface.clone(),
            None => {
                self.fold_ascii();
                std::mem::take(&mut self.kana)
            }
        };
        *self = State::default();
        committed
    }

    fn build_candidates(&self, dictionary: &Dictionary) -> Vec<Candidate> {
        use CandidateKind::{Hiragana, Katakana, Prediction, Raw};
        let reading = self.reading();
        if reading.is_empty() {
            return Vec::new();
        }
        let raw = format!("{}{}", self.kana, self.ascii);
        let english = guess(&self.ascii) == LanguageGuess::English;

        let mut out: Vec<Candidate> = Vec::new();
        let mut push = |surface: String, kind| {
            if !out.iter().any(|c| c.surface == surface) {
                out.push(Candidate { surface, kind });
            }
        };
        if english {
            push(raw.clone(), Raw);
            if parse(&self.ascii).unreadable {
                return out;
            }
        }
        dictionary
            .exact(&reading)
            .for_each(|s| push(s.to_string(), CandidateKind::Dictionary));
        if let Some((surface, rest)) = dictionary.longest_prefix(&reading) {
            push(format!("{surface}{rest}"), CandidateKind::Dictionary);
        }
        push(reading.clone(), Hiragana);
        push(to_katakana(&reading), Katakana);
        // 1文字では候補が広がりすぎるので、2文字目から予測する
        if reading.chars().nth(1).is_some() {
            dictionary
                .predictions(&reading)
                .take(MAX_PREDICTIONS)
                .for_each(|s| push(s.to_string(), Prediction));
        }
        push(raw, Raw);
        out
    }

    fn update(&self, committed: String) -> SessionUpdate {
        let composing = match self.selected {
            Some(i) => self.candidates[i].surface.clone(),
            None => self.unconverted(),
        };
        SessionUpdate {
            committed,
            composing,
            candidates: self.candidates.clone(),
            selected: self.selected.map(|i| i as u32),
            language: self.language(),
        }
    }
}

/// 濁点・半濁点・小文字キー。標準的なフリック入力と同じ順に巡回する。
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
