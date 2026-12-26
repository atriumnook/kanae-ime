//! 変換エンジンの抽象。入力状態機械はこれだけを見る。

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum CandidateKind {
    Dictionary,
    Prediction,
    Correction,
    Hiragana,
    Katakana,
    Raw,
    /// 自分で登録した定型文。学習には渡さない
    Phrase,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ConverterKind {
    Builtin,
    Mozc,
}

/// 候補。`id` は、確定を変換エンジンへ伝えるときの番号。エンジンが出したものでなければ None
#[derive(Debug, Clone, PartialEq, Eq)]
pub(crate) struct Entry {
    pub id: Option<i32>,
    pub surface: String,
    pub kind: CandidateKind,
    /// 学習した内容から出たもの
    pub is_learned: bool,
}

impl Entry {
    /// エンジンによらない候補
    pub fn own(surface: impl Into<String>, kind: CandidateKind) -> Self {
        Self {
            id: None,
            surface: surface.into(),
            kind,
            is_learned: false,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub(crate) struct Segment {
    pub reading: String,
    pub entries: Vec<Entry>,
}

/// 自分で登録した単語。`pos` は Mozc の品詞の名前(「名詞」「人名」など)
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct UserWord {
    pub reading: String,
    pub surface: String,
    pub pos: String,
}

pub(crate) trait Converter: Send {
    fn kind(&self) -> ConverterKind;

    /// 文節に分けて変換する。`sizes` は先頭からの各文節の文字数で、残りは自動で分ける。
    /// 返す文節の読みをつなぐと必ず `reading` に戻り、どの文節にも候補が1つ以上ある。
    fn convert(&mut self, reading: &str, sizes: &[u8]) -> Option<Vec<Segment>>;

    /// 読み全体の候補と、続きの予測
    fn predict(&mut self, reading: &str) -> Vec<Entry>;

    /// 直前の `convert` の結果から確定する
    fn commit_conversion(&mut self, ids: &[i32]);
    /// 直前の `predict` の結果から確定する
    fn commit_prediction(&mut self, id: i32);
    /// エンジンの候補によらずに確定した文字列を伝える。
    /// `continues` なら、直前の確定と合わせて1回の確定とみなす。
    fn commit_text(&mut self, reading: &str, text: &str, continues: bool);
    /// 直前の1回の確定で学習した内容を取り消し、前後の文脈を忘れる
    fn undo_learning(&mut self);
    /// 直前の `convert` か `predict` が出したこの候補を、学習した内容から消す
    fn forget(&mut self, reading: &str, surface: &str);

    /// 登録した単語をまるごと入れ替え、受け付けた件数を返す
    fn set_words(&mut self, words: &[UserWord]) -> usize;
    /// 漢字かな交じりの文字列の読み。わからなければ None
    fn reading_of(&mut self, text: &str) -> Option<String>;

    fn reset_context(&mut self);
    fn set_private(&mut self, is_private: bool);
    /// 濁点、半濁点、小さい字を省いた読みでも引くか
    fn set_loose(&mut self, is_loose: bool);
    fn save(&mut self);
    fn clear_learning(&mut self);
}
