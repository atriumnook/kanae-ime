//! Kanae の入力コア。OS にも UI にも依存しない。
//! 外との境界は `kanae.udl` で決める。

mod detect;
mod dictionary;
mod romaji;
mod session;

pub use detect::{LanguageGuess, detect_language};
pub use dictionary::{Candidate, CandidateKind, DictionaryError};
pub use romaji::{RomajiResult, convert_romaji};
pub use session::{InputSession, SessionUpdate};

pub fn core_version() -> String {
    env!("CARGO_PKG_VERSION").to_string()
}

uniffi::include_scaffolding!("kanae");
