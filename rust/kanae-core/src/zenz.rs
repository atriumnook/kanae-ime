//! 文脈に合う表記を選び直す。言語モデル nagamochi は `libkanae_zenz.so`(native/zenz-bridge)を実行時に読み込んで使う。
//! v0.10 までのモデル Zenz の名前が、型やファイルの名前に残っている。
//!
//! 選ぶのは変換エンジンが出した候補の中からだけなので、読みと違う文にはならない。

use std::ffi::{CString, c_char, c_int, c_void};
use std::ptr::NonNull;
use std::sync::Mutex;
use std::sync::atomic::{AtomicI32, Ordering};
use std::time::{Duration, Instant};

use libloading::Library;

use crate::dictionary::to_katakana;

/// `kanae_zenz.h` の KANAE_ZENZ_ABI と同じ値
const ABI: u32 = 2;
/// モデルが学習したときの文脈の長さ
const CONTEXT_CHARS: usize = 40;
/// 差がこれより小さければ、変換エンジンの選んだ表記のままにする。
/// これより小さくしても、正解の増え方は止まり、合っていた変換を悪くすることは減らない(examples/conversion_eval.rs)
const MARGIN: f32 = 1.0;
/// 前に自分で選んだ表記は、はっきり合わないときだけ替える
const LEARNED_MARGIN: f32 = 4.0;

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum ZenzError {
    LibraryNotFound,
    VersionMismatch,
    BrokenModel,
}

impl std::fmt::Display for ZenzError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str(match self {
            Self::LibraryNotFound => "AI変換のライブラリを読めません",
            Self::VersionMismatch => "AI変換のライブラリの版が合いません",
            Self::BrokenModel => "AI変換のモデルを読めません",
        })
    }
}
impl std::error::Error for ZenzError {}

/// ある時点の変換の写し。選び直している間も、もとの入力は待たせない
#[derive(Debug)]
pub struct Draft {
    /// 写したときの、入力の状態の番号
    pub(crate) generation: u64,
    pub(crate) reading: String,
    pub(crate) segments: Vec<DraftSegment>,
    stop: AtomicI32,
}

#[derive(Debug, Clone, Default, PartialEq, Eq)]
pub(crate) struct DraftSegment {
    /// 変換エンジンが選んだ表記
    pub surface: String,
    /// 代わりにしてよい表記。空なら替えない
    pub others: Vec<String>,
    pub is_learned: bool,
}

impl Draft {
    pub(crate) fn new(generation: u64, reading: String, segments: Vec<DraftSegment>) -> Self {
        Self {
            generation,
            reading,
            segments,
            stop: AtomicI32::new(0),
        }
    }

    /// 計算の途中なら、やめさせる
    pub fn stop(&self) {
        self.stop.store(1, Ordering::Relaxed);
    }
}

/// 計算をやめる条件
struct Limit<'a> {
    deadline: Instant,
    stop: &'a AtomicI32,
}

/// 言語モデル。どちらも、途中でやめたら None
trait Model {
    /// `prefix` に続く `text` の各文字について、一番ありそうな字との対数確率の差。字の先頭のバイトの位置に置く
    fn read(&mut self, prompt: &str, prefix: &str, text: &str, limit: &Limit) -> Option<Vec<f32>>;
    /// `prefix` の次に各候補が来る対数確率。`ends` なら、そこで文が終わることも含める
    fn score(
        &mut self,
        prompt: &str,
        prefix: &str,
        candidates: &[&str],
        ends: bool,
        limit: &Limit,
    ) -> Option<Vec<f32>>;
}

/// 文節ごとの表記を選び直す。途中でやめたら、そこまでに選んだ分だけを替える
fn choose(
    model: &mut impl Model,
    draft: &Draft,
    context: &str,
    margin: f32,
    limit: &Limit,
) -> Vec<String> {
    let prompt = prompt(context, &draft.reading);
    let segments = &draft.segments;
    let mut chosen: Vec<&str> = segments.iter().map(|s| s.surface.as_str()).collect();
    // gaps は base バイト目から先の値
    let mut gaps = model.read(&prompt, "", &chosen.concat(), limit);
    let mut base = 0;
    let mut at = 0;
    for (i, segment) in segments.iter().enumerate() {
        let Some(known) = &gaps else { break };
        let end = at + chosen[i].len();
        // モデルも同じ字を選ぶ文節は、比べるまでもない
        if !segment.others.is_empty() && known[at - base..end - base].iter().any(|&gap| gap > 0.0) {
            let candidates: Vec<&str> = std::iter::once(chosen[i])
                .chain(segment.others.iter().map(String::as_str))
                .collect();
            let ends = i + 1 == segments.len();
            let prefix = chosen[..i].concat();
            let Some(scores) = model.score(&prompt, &prefix, &candidates, ends, limit) else {
                break;
            };
            let margin = if segment.is_learned {
                LEARNED_MARGIN
            } else {
                margin
            };
            let best = (1..scores.len()).max_by(|&a, &b| scores[a].total_cmp(&scores[b]));
            if let Some(best) = best.filter(|&b| scores[b] - scores[0] > margin) {
                chosen[i] = candidates[best];
                // 前が替わると、続きのありそうな字も変わる
                if segments[i + 1..].iter().any(|s| !s.others.is_empty()) {
                    base = at + chosen[i].len();
                    let (prefix, rest) = chosen.split_at(i + 1);
                    gaps = model.read(&prompt, &prefix.concat(), &rest.concat(), limit);
                } else {
                    break;
                }
            }
        }
        at += chosen[i].len();
    }
    chosen.into_iter().map(str::to_string).collect()
}

/// モデルが学習したときと同じ形にする。私用領域の字は、文脈、読み、変換結果の始まりの印
fn prompt(context: &str, reading: &str) -> String {
    // 前の行の話は、続きとは限らない
    let line = context.rsplit('\n').next().unwrap_or_default();
    let skip = line.chars().count().saturating_sub(CONTEXT_CHARS);
    let context: String = line.chars().skip(skip).collect();
    let mut out = String::new();
    if !context.is_empty() {
        out.push('\u{EE02}');
        out.push_str(&context);
    }
    out.push('\u{EE00}');
    out.push_str(&to_katakana(reading));
    out.push('\u{EE01}');
    out
}

/// 言語モデル。読み込みにも計算にも時間がかかるので、画面とは別のスレッドで使う
pub struct Zenz {
    native: Mutex<Native>,
}

impl Zenz {
    /// `fast_library` は、新しい CPU の命令を使う版。この端末で動くなら、そちらを使う
    pub fn new(library: String, fast_library: String, model: String) -> Result<Self, ZenzError> {
        let library = if has_fast_instructions() {
            fast_library
        } else {
            library
        };
        Ok(Self {
            native: Mutex::new(Native::open(&library, &model)?),
        })
    }

    /// `draft` の文節ごとの表記。`context` は、入力先でカーソルの前にある文
    pub fn refine(
        &self,
        draft: std::sync::Arc<Draft>,
        context: String,
        limit_ms: u32,
    ) -> Vec<String> {
        self.refine_with(&draft, &context, limit_ms, MARGIN)
    }

    /// `margin` は、変換エンジンの選んだ表記から替えるのに要る差。examples/conversion_eval.rs で決める
    pub fn refine_with(
        &self,
        draft: &Draft,
        context: &str,
        limit_ms: u32,
        margin: f32,
    ) -> Vec<String> {
        let limit = Limit {
            deadline: Instant::now() + Duration::from_millis(limit_ms.into()),
            stop: &draft.stop,
        };
        choose(&mut *self.lock(), draft, context, margin, &limit)
    }

    /// 候補によらず、モデルが自由に書いた変換。良さの上限を調べるためのもので、読みと違うこともある
    pub fn write(&self, reading: &str, context: &str) -> Option<String> {
        self.lock().write(&prompt(context, reading))
    }

    fn lock(&self) -> std::sync::MutexGuard<'_, Native> {
        self.native.lock().unwrap_or_else(|e| e.into_inner())
    }
}

/// build.sh で fast の版に使う命令が、すべてあるか
fn has_fast_instructions() -> bool {
    #[cfg(target_arch = "aarch64")]
    {
        use std::arch::is_aarch64_feature_detected as has;
        has!("dotprod") && has!("i8mm") && has!("fp16")
    }
    #[cfg(not(target_arch = "aarch64"))]
    false
}

type Handle = *mut c_void;

#[repr(C)]
struct NativeLimit {
    ms: i32,
    stop: *const i32,
}

impl From<&Limit<'_>> for NativeLimit {
    fn from(limit: &Limit) -> Self {
        let left = limit.deadline.saturating_duration_since(Instant::now());
        // 期限より前にやめさせないよう、切り上げる
        let ms = left.as_nanos().div_ceil(1_000_000);
        Self {
            ms: ms.try_into().unwrap_or(i32::MAX),
            stop: limit.stop.as_ptr(),
        }
    }
}

/// `kanae_zenz.h` の関数。順番も同じにしてある
struct Api {
    close: unsafe extern "C" fn(Handle),
    read: unsafe extern "C" fn(
        Handle,
        *const c_char,
        *const c_char,
        *const c_char,
        *mut f32,
        NativeLimit,
    ) -> c_int,
    score: unsafe extern "C" fn(
        Handle,
        *const c_char,
        *const c_char,
        *const c_char,
        usize,
        c_int,
        *mut f32,
        NativeLimit,
    ) -> c_int,
    write: unsafe extern "C" fn(Handle, *const c_char, *mut c_char, usize, NativeLimit) -> c_int,
}

struct Native {
    api: Api,
    handle: NonNull<c_void>,
}

// SAFETY: ハンドルは特定のスレッドに結び付かず、使うのは常に Mutex 越しの1か所だけ
unsafe impl Send for Native {}

impl Native {
    fn open(library: &str, model: &str) -> Result<Self, ZenzError> {
        let not_found = |_| ZenzError::LibraryNotFound;
        let model = CString::new(model).map_err(|_| ZenzError::BrokenModel)?;
        // SAFETY: 読むのは同じリポジトリで作った .so で、各関数の型は kanae_zenz.h に合わせてある。
        // 版の番号を先に確かめ、合わなければほかの関数は呼ばない
        unsafe {
            let library = Library::new(library).map_err(not_found)?;
            macro_rules! get {
                ($name:literal) => {
                    *library
                        .get(concat!("kanae_zenz_", $name, "\0").as_bytes())
                        .map_err(not_found)?
                };
            }
            let abi: unsafe extern "C" fn() -> u32 = get!("abi");
            if abi() != ABI {
                return Err(ZenzError::VersionMismatch);
            }
            let open: unsafe extern "C" fn(*const c_char, c_int) -> Handle = get!("open");
            let api = Api {
                close: get!("close"),
                read: get!("read"),
                score: get!("score"),
                write: get!("write"),
            };
            let handle = NonNull::new(open(model.as_ptr(), 0)).ok_or(ZenzError::BrokenModel)?;
            // ハンドルより先に .so が外れないように、外さずに残す
            std::mem::forget(library);
            Ok(Self { api, handle })
        }
    }

    fn write(&mut self, prompt: &str) -> Option<String> {
        let prompt = CString::new(prompt).ok()?;
        let mut out = vec![0u8; 4096];
        let limit = NativeLimit {
            ms: 60_000,
            stop: std::ptr::null(),
        };
        // SAFETY: handle は open が返したもので、Drop まで有効。out の長さを渡している
        let ok = unsafe {
            (self.api.write)(
                self.handle.as_ptr(),
                prompt.as_ptr(),
                out.as_mut_ptr().cast(),
                out.len(),
                limit,
            )
        };
        let end = out.iter().position(|&b| b == 0)?;
        out.truncate(end);
        (ok != 0).then(|| String::from_utf8_lossy(&out).into_owned())
    }
}

// SAFETY(以下の呼び出し共通): handle は open が返したもので、Drop まで有効。文字列は呼び出しの間だけ使われる。
// 書き込み先は、kanae_zenz.h にある個数だけ取ってある
impl Model for Native {
    fn read(&mut self, prompt: &str, prefix: &str, text: &str, limit: &Limit) -> Option<Vec<f32>> {
        let mut gaps = vec![0.0; text.len() + 1];
        let (prompt, prefix) = (CString::new(prompt).ok()?, CString::new(prefix).ok()?);
        let text = CString::new(text).ok()?;
        let ok = unsafe {
            (self.api.read)(
                self.handle.as_ptr(),
                prompt.as_ptr(),
                prefix.as_ptr(),
                text.as_ptr(),
                gaps.as_mut_ptr(),
                limit.into(),
            )
        };
        (ok != 0).then_some(gaps)
    }

    fn score(
        &mut self,
        prompt: &str,
        prefix: &str,
        candidates: &[&str],
        ends: bool,
        limit: &Limit,
    ) -> Option<Vec<f32>> {
        let mut scores = vec![0.0; candidates.len()];
        let joined = CString::new(candidates.join("\u{1F}")).ok()?;
        let (prompt, prefix) = (CString::new(prompt).ok()?, CString::new(prefix).ok()?);
        let ok = unsafe {
            (self.api.score)(
                self.handle.as_ptr(),
                prompt.as_ptr(),
                prefix.as_ptr(),
                joined.as_ptr(),
                candidates.len(),
                ends.into(),
                scores.as_mut_ptr(),
                limit.into(),
            )
        };
        (ok != 0).then_some(scores)
    }
}

impl Drop for Native {
    fn drop(&mut self) {
        unsafe { (self.api.close)(self.handle.as_ptr()) };
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// 決まった文を正解とみなすモデル。`patience` 回だけ答える
    struct Fake {
        answer: &'static str,
        strength: f32,
        patience: usize,
        scored: Vec<Vec<String>>,
    }

    fn fake(answer: &'static str) -> Fake {
        Fake {
            answer,
            strength: MARGIN + 1.0,
            patience: 99,
            scored: Vec::new(),
        }
    }

    impl Fake {
        fn spend(&mut self) -> Option<()> {
            self.patience = self.patience.checked_sub(1)?;
            Some(())
        }
    }

    impl Model for Fake {
        fn read(&mut self, _: &str, prefix: &str, text: &str, _: &Limit) -> Option<Vec<f32>> {
            self.spend()?;
            let same = |at: usize, c: char| {
                self.answer
                    .get(at..)
                    .is_some_and(|rest| rest.starts_with(c))
            };
            let mut gaps = vec![0.0; text.len() + 1];
            for (at, c) in text.char_indices() {
                if !same(prefix.len() + at, c) {
                    gaps[at] = 1.0;
                }
            }
            Some(gaps)
        }

        fn score(
            &mut self,
            _: &str,
            prefix: &str,
            candidates: &[&str],
            _: bool,
            _: &Limit,
        ) -> Option<Vec<f32>> {
            self.spend()?;
            self.scored
                .push(candidates.iter().map(|c| c.to_string()).collect());
            let fits = |c: &&str| self.answer.starts_with(&format!("{prefix}{c}"));
            let score = |c| if fits(c) { 0.0 } else { -self.strength };
            Some(candidates.iter().map(score).collect())
        }
    }

    fn segment(surfaces: &[&str]) -> DraftSegment {
        DraftSegment {
            surface: surfaces[0].into(),
            others: surfaces[1..].iter().map(|s| s.to_string()).collect(),
            is_learned: false,
        }
    }

    fn run(model: &mut Fake, segments: Vec<DraftSegment>) -> String {
        let draft = Draft::new(0, "よみ".into(), segments);
        let limit = Limit {
            deadline: Instant::now(),
            stop: &draft.stop,
        };
        choose(model, &draft, "", MARGIN, &limit).concat()
    }

    #[test]
    fn only_the_segments_that_do_not_fit_are_compared() {
        let segments = vec![
            segment(&["薬が", "クスリが"]),
            segment(&["聞く", "効く", "菊"]),
        ];
        let mut model = fake("薬が効く");
        assert_eq!(run(&mut model, segments), "薬が効く");
        assert_eq!(model.scored, [["聞く", "効く", "菊"]]);
    }

    #[test]
    fn small_differences_and_chosen_words_are_left_alone() {
        let close = |strength, is_learned| {
            let mut model = fake("効く");
            model.strength = strength;
            let mut only = segment(&["聞く", "効く"]);
            only.is_learned = is_learned;
            run(&mut model, vec![only])
        };
        assert_eq!(close(MARGIN - 0.1, false), "聞く");
        assert_eq!(close(MARGIN + 0.1, false), "効く");
        assert_eq!(close(LEARNED_MARGIN - 0.1, true), "聞く");
        assert_eq!(close(LEARNED_MARGIN + 0.1, true), "効く");
        // 替えてはいけない文節は、比べもしない
        assert_eq!(run(&mut fake("効く"), vec![segment(&["聞く"])]), "聞く");
    }

    #[test]
    fn stopping_midway_keeps_what_was_decided() {
        let segments = || vec![segment(&["機", "木"]), segment(&["聞く", "効く"])];
        for (patience, expected) in [(0, "機聞く"), (1, "機聞く"), (2, "木聞く"), (9, "木効く")]
        {
            let mut model = fake("木効く");
            model.patience = patience;
            assert_eq!(run(&mut model, segments()), expected, "{patience}");
        }
    }

    #[test]
    fn the_prompt_is_katakana_after_the_last_line() {
        assert_eq!(prompt("", "きょうは"), "\u{EE00}キョウハ\u{EE01}");
        assert_eq!(
            prompt("前の行\nこの薬は", "きく"),
            "\u{EE02}この薬は\u{EE00}キク\u{EE01}"
        );
        let long = "あ".repeat(100);
        assert_eq!(
            prompt(&long, "き").chars().filter(|&c| c == 'あ').count(),
            40
        );
    }

    #[test]
    fn missing_library_is_an_error() {
        let missing = "/nonexistent/libkanae_zenz.so".to_string();
        assert_eq!(
            Zenz::new(missing.clone(), missing, "/tmp/model".into()).err(),
            Some(ZenzError::LibraryNotFound)
        );
    }

    /// 切り捨てると、時間切れなのに時間内に終わったように見え、計測で「完了」と数えてしまう
    #[test]
    fn native_limit_never_ends_before_the_deadline() {
        let stop = AtomicI32::new(0);
        for micros in [
            0, 1, 999, 1_000, 1_001, 299_999, 300_000, 1_499_001, 1_500_000,
        ] {
            let deadline = Instant::now() + Duration::from_micros(micros);
            let native = NativeLimit::from(&Limit {
                deadline,
                stop: &stop,
            });
            // 渡した時間が過ぎたときには、必ず期限も過ぎている
            let ends = Instant::now() + Duration::from_millis(native.ms as u64);
            assert!(
                ends >= deadline,
                "{micros} マイクロ秒で {} ミリ秒",
                native.ms
            );
            assert!(u128::from(native.ms as u64) <= u128::from(micros).div_ceil(1_000));
        }
    }
}
