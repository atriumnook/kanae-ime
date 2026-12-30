//! `libkanae_mozc.so`(native/mozc-bridge)を実行時に読み込んで使う。

use std::collections::HashSet;
use std::ffi::{CStr, CString, c_char, c_int, c_void};
use std::ptr::NonNull;

use libloading::Library;

use crate::converter::{CandidateKind, Converter, ConverterKind, Entry, Segment, UserWord};

/// `kanae_mozc.h` の KANAE_MOZC_ABI と同じ値
const ABI: u32 = 4;

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum MozcError {
    LibraryNotFound,
    VersionMismatch,
    BrokenData,
}

impl std::fmt::Display for MozcError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str(match self {
            Self::LibraryNotFound => "Mozc のライブラリを読めません",
            Self::VersionMismatch => "Mozc のライブラリの版が合いません",
            Self::BrokenData => "Mozc の辞書を読めません",
        })
    }
}
impl std::error::Error for MozcError {}

type Handle = *mut c_void;

/// `kanae_mozc.h` の関数。順番も同じにしてある
struct Api {
    close: unsafe extern "C" fn(Handle),
    set_private: unsafe extern "C" fn(Handle, c_int),
    set_loose: unsafe extern "C" fn(Handle, c_int),
    convert: unsafe extern "C" fn(Handle, *const c_char, *const u8, usize) -> *mut c_char,
    predict: unsafe extern "C" fn(Handle, *const c_char) -> *mut c_char,
    free: unsafe extern "C" fn(*mut c_char),
    commit_conversion: unsafe extern "C" fn(Handle, *const i32, usize) -> c_int,
    commit_prediction: unsafe extern "C" fn(Handle, i32) -> c_int,
    commit_text: unsafe extern "C" fn(Handle, *const c_char, *const c_char, c_int),
    undo_learning: unsafe extern "C" fn(Handle) -> c_int,
    forget: unsafe extern "C" fn(Handle, *const c_char, *const c_char) -> c_int,
    reset_context: unsafe extern "C" fn(Handle),
    set_words: unsafe extern "C" fn(Handle, *const c_char) -> c_int,
    reading: unsafe extern "C" fn(Handle, *const c_char) -> *mut c_char,
    sync: unsafe extern "C" fn(Handle),
    clear_history: unsafe extern "C" fn(Handle),
}

pub(crate) struct Mozc {
    api: Api,
    handle: NonNull<c_void>,
}

// SAFETY: ハンドルは特定のスレッドに結び付かず、使うのは常に &mut 越しの1か所だけ
unsafe impl Send for Mozc {}

impl Mozc {
    pub fn open(library: &str, profile_dir: &str) -> Result<Self, MozcError> {
        let not_found = |_| MozcError::LibraryNotFound;
        let profile = CString::new(profile_dir).map_err(|_| MozcError::BrokenData)?;
        // SAFETY: 読むのは同じリポジトリで作った .so で、各関数の型は kanae_mozc.h に合わせてある。
        // 版の番号を先に確かめ、合わなければほかの関数は呼ばない
        unsafe {
            let library = Library::new(library).map_err(not_found)?;
            macro_rules! get {
                ($name:literal) => {
                    *library
                        .get(concat!("kanae_mozc_", $name, "\0").as_bytes())
                        .map_err(not_found)?
                };
            }
            let abi: unsafe extern "C" fn() -> u32 = get!("abi");
            if abi() != ABI {
                return Err(MozcError::VersionMismatch);
            }
            let open: unsafe extern "C" fn(*const c_char) -> Handle = get!("open");
            let api = Api {
                close: get!("close"),
                set_private: get!("set_private"),
                set_loose: get!("set_loose"),
                convert: get!("convert"),
                predict: get!("predict"),
                free: get!("free"),
                commit_conversion: get!("commit_conversion"),
                commit_prediction: get!("commit_prediction"),
                commit_text: get!("commit_text"),
                undo_learning: get!("undo_learning"),
                forget: get!("forget"),
                reset_context: get!("reset_context"),
                set_words: get!("set_words"),
                reading: get!("reading"),
                sync: get!("sync"),
                clear_history: get!("clear_history"),
            };
            let handle = NonNull::new(open(profile.as_ptr())).ok_or(MozcError::BrokenData)?;
            // Mozc はスレッドの終わりに片付ける値を持つので、先に .so を外すと落ちる。外さずに残す
            std::mem::forget(library);
            Ok(Self { api, handle })
        }
    }

    /// 返ってきた文字列を写し、解放する
    fn take_text(&self, result: *mut c_char) -> Option<String> {
        if result.is_null() {
            return None;
        }
        // SAFETY: NULL でなければ、NUL で終わる文字列で、free まで有効
        let text = unsafe { CStr::from_ptr(result) }
            .to_string_lossy()
            .into_owned();
        unsafe { (self.api.free)(result) };
        Some(text)
    }

    fn take(&self, result: *mut c_char) -> Option<Vec<Segment>> {
        parse(&self.take_text(result)?)
    }
}

/// 書式は `kanae_mozc.h` の先頭を参照。1つでも読めなければ全体を捨てる
fn parse(text: &str) -> Option<Vec<Segment>> {
    text.split('\u{1E}')
        .map(|segment| {
            let mut fields = segment.split('\u{1F}');
            let reading = fields.next()?.to_string();
            let mut entries: Vec<Entry> = Vec::new();
            for field in fields {
                let entry = parse_entry(field)?;
                // 全角と半角の説明だけが違う同じ表記が、いくつも来ることがある
                if !entries.iter().any(|e| e.surface == entry.surface) {
                    entries.push(entry);
                }
            }
            (!reading.is_empty() && !entries.is_empty()).then_some(Segment { reading, entries })
        })
        .collect()
}

fn parse_entry(field: &str) -> Option<Entry> {
    let (head, surface) = field.split_once('\u{1D}')?;
    let mark = head.get(..1)?;
    let kind = match mark.to_ascii_uppercase().as_str() {
        "C" => CandidateKind::Dictionary,
        "P" => CandidateKind::Prediction,
        "S" => CandidateKind::Correction,
        "H" => CandidateKind::Hiragana,
        "K" => CandidateKind::Katakana,
        _ => return None,
    };
    Some(Entry {
        id: Some(head[1..].parse().ok()?),
        surface: surface.to_string(),
        kind,
        is_learned: mark.starts_with(|c: char| c.is_ascii_lowercase()),
    })
}

/// Mozc は「？」などの全角の英数字と記号や、数字に続く「、」「ー」を、半角にした読みで返す。打ったままの読みに戻す。
/// ほかの字が変わっていたら、画面の文字と食い違うので使わない
fn as_typed(mut segments: Vec<Segment>, reading: &str) -> Option<Vec<Segment>> {
    let half = |c: char| match c {
        '！'..='～' => char::from_u32(c as u32 - 0xFEE0).unwrap_or(c),
        '\u{3000}' => ' ',
        '”' => '"',
        '’' => '\'',
        '￥' => '\\',
        '〜' => '~',
        // 数字の前後では、これらも数字用の記号になる
        'ー' | '−' => '-',
        '、' => ',',
        '。' => '.',
        _ => c,
    };
    let mut typed = reading.chars();
    for segment in &mut segments {
        let own: String = typed
            .by_ref()
            .take(segment.reading.chars().count())
            .collect();
        if !own.chars().map(half).eq(segment.reading.chars().map(half)) {
            return None;
        }
        keep_marks(&mut segment.entries, &own);
        segment.reading = own;
    }
    typed.next().is_none().then_some(segments)
}

/// 数字に続く「、」と「。」は、候補でも「,」と「.」になる。打ったとおりの記号に戻す
fn keep_marks(entries: &mut Vec<Entry>, reading: &str) {
    for (typed, changed) in [('、', [',', '，']), ('。', ['.', '．'])] {
        let count = reading.matches(typed).count();
        for entry in entries.iter_mut() {
            if entry.surface.matches(changed).count() == count {
                entry.surface = entry.surface.replace(changed, &typed.to_string());
            }
        }
    }
    let mut seen = HashSet::new();
    entries.retain(|e| seen.insert(e.surface.clone()));
}

/// NUL を含む入力は変換できない
fn c_string(text: &str) -> Option<CString> {
    CString::new(text).ok()
}

// SAFETY(以下の呼び出し共通): handle は open が返したもので、Drop まで有効。文字列は呼び出しの間だけ使われる
impl Converter for Mozc {
    fn kind(&self) -> ConverterKind {
        ConverterKind::Mozc
    }

    fn convert(&mut self, reading: &str, sizes: &[u8]) -> Option<Vec<Segment>> {
        let c = c_string(reading)?;
        let result = unsafe {
            (self.api.convert)(
                self.handle.as_ptr(),
                c.as_ptr(),
                sizes.as_ptr(),
                sizes.len(),
            )
        };
        as_typed(self.take(result)?, reading)
    }

    fn predict(&mut self, reading: &str) -> Vec<Entry> {
        let Some(c) = c_string(reading) else {
            return Vec::new();
        };
        let result = unsafe { (self.api.predict)(self.handle.as_ptr(), c.as_ptr()) };
        self.take(result)
            .and_then(|mut segments| segments.pop())
            .map_or(Vec::new(), |mut segment| {
                keep_marks(&mut segment.entries, reading);
                segment.entries
            })
    }

    fn commit_conversion(&mut self, ids: &[i32]) {
        unsafe { (self.api.commit_conversion)(self.handle.as_ptr(), ids.as_ptr(), ids.len()) };
    }

    fn commit_prediction(&mut self, id: i32) {
        unsafe { (self.api.commit_prediction)(self.handle.as_ptr(), id) };
    }

    fn commit_text(&mut self, reading: &str, text: &str, continues: bool) {
        if let (Some(reading), Some(text)) = (c_string(reading), c_string(text)) {
            unsafe {
                (self.api.commit_text)(
                    self.handle.as_ptr(),
                    reading.as_ptr(),
                    text.as_ptr(),
                    continues.into(),
                )
            };
        }
    }

    fn undo_learning(&mut self) {
        unsafe { (self.api.undo_learning)(self.handle.as_ptr()) };
    }

    fn forget(&mut self, reading: &str, surface: &str) {
        if let (Some(reading), Some(surface)) = (c_string(reading), c_string(surface)) {
            unsafe {
                (self.api.forget)(self.handle.as_ptr(), reading.as_ptr(), surface.as_ptr());
            };
        }
    }

    fn set_words(&mut self, words: &[UserWord]) -> usize {
        let line = |w: &UserWord| format!("{}\u{1F}{}\u{1F}{}", w.reading, w.surface, w.pos);
        let lines: Vec<String> = words.iter().map(line).collect();
        let Some(c) = c_string(&lines.join("\u{1E}")) else {
            return 0;
        };
        let count = unsafe { (self.api.set_words)(self.handle.as_ptr(), c.as_ptr()) };
        usize::try_from(count).unwrap_or(0)
    }

    fn reading_of(&mut self, text: &str) -> Option<String> {
        let c = c_string(text)?;
        let result = unsafe { (self.api.reading)(self.handle.as_ptr(), c.as_ptr()) };
        self.take_text(result).filter(|r| !r.is_empty())
    }

    fn reset_context(&mut self) {
        unsafe { (self.api.reset_context)(self.handle.as_ptr()) };
    }

    fn set_private(&mut self, is_private: bool) {
        unsafe { (self.api.set_private)(self.handle.as_ptr(), is_private.into()) };
    }

    fn set_loose(&mut self, is_loose: bool) {
        unsafe { (self.api.set_loose)(self.handle.as_ptr(), is_loose.into()) };
    }

    fn save(&mut self) {
        unsafe { (self.api.sync)(self.handle.as_ptr()) };
    }

    fn clear_learning(&mut self) {
        unsafe { (self.api.clear_history)(self.handle.as_ptr()) };
    }
}

impl Drop for Mozc {
    fn drop(&mut self) {
        unsafe { (self.api.close)(self.handle.as_ptr()) };
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn full_width_marks_in_the_reading_are_kept_as_typed() {
        let halved = || parse("なに\u{1F}C0\u{1D}何\u{1E}?!\u{1F}C0\u{1D}？！").unwrap();
        let readings = |typed| {
            as_typed(halved(), typed).map(|s| s.into_iter().map(|s| s.reading).collect::<Vec<_>>())
        };
        assert_eq!(
            readings("なに？！"),
            Some(vec!["なに".into(), "？！".into()])
        );
        assert_eq!(readings("なに?！"), Some(vec!["なに".into(), "?！".into()]));
        let number = parse("10,2.−3\u{1F}C0\u{1D}10、2。ー3").unwrap();
        assert_eq!(
            as_typed(number, "10、2。ー3").unwrap()[0].reading,
            "10、2。ー3"
        );
        let comma =
            parse("10,11\u{1F}C0\u{1D}10,11\u{1F}C1\u{1D}10，11\u{1F}C2\u{1D}1011").unwrap();
        let entries = as_typed(comma, "10、11").unwrap().remove(0).entries;
        let shown: Vec<_> = entries.iter().map(|e| (e.id, e.surface.as_str())).collect();
        assert_eq!(shown, [(Some(0), "10、11"), (Some(2), "1011")]);
        // 桁の区切りのように、打っていない記号が混じる候補は替えない
        let digits = parse("1,2\u{1F}C0\u{1D}1,2\u{1F}C1\u{1D}1,000,2").unwrap();
        let entries = as_typed(digits, "1、2").unwrap().remove(0).entries;
        assert_eq!(entries[1].surface, "1,000,2");
        let quotes = parse(" \"'\\\u{1F}C0\u{1D}x").unwrap();
        assert_eq!(as_typed(quotes, "　”’￥").unwrap()[0].reading, "　”’￥");
        let wave = parse("ね~\u{1F}C0\u{1D}ね〜").unwrap();
        assert!(as_typed(wave, "ね〜").is_some());
        for other in ["なに？", "なに？！。", "なね？！", ""] {
            assert_eq!(readings(other), None, "{other}");
        }
    }

    #[test]
    fn parses_segments_and_rejects_broken_text() {
        let s = parse("きょう\u{1F}C0\u{1D}今日\u{1F}K-13\u{1D}キョウ\u{1E}は\u{1F}c0\u{1D}は")
            .unwrap();
        assert_eq!(s.len(), 2);
        assert_eq!(s[0].entries[1].id, Some(-13));
        assert_eq!(s[0].entries[1].kind, CandidateKind::Katakana);
        assert!(s[1].entries[0].is_learned && !s[0].entries[0].is_learned);
        for broken in [
            "",
            "きょう",
            "きょう\u{1F}X0\u{1D}今日",
            "きょう\u{1F}C\u{1D}今日",
        ] {
            assert_eq!(parse(broken), None, "{broken:?}");
        }
    }

    #[test]
    fn missing_library_is_an_error() {
        assert_eq!(
            Mozc::open("/nonexistent/libkanae_mozc.so", "/tmp").err(),
            Some(MozcError::LibraryNotFound)
        );
    }
}
