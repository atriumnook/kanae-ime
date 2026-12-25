//! Kanae の入力コア。OS にも UI にも依存しない。
//! 外との境界は `kanae.udl` で決める。

mod converter;
mod detect;
mod dictionary;
mod mozc;
mod romaji;
mod session;
mod supplement;

pub use converter::{CandidateKind, ConverterKind};
pub use detect::{LanguageGuess, detect_language};
pub use dictionary::DictionaryError;
pub use mozc::MozcError;
pub use romaji::{RomajiResult, convert_romaji};
pub use session::{Candidate, InputSession, LiveSettings, Phase, SessionUpdate, TextRange};

pub fn core_version() -> String {
    env!("CARGO_PKG_VERSION").to_string()
}

uniffi::include_scaffolding!("kanae");
