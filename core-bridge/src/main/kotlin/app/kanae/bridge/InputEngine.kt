package app.kanae.bridge

/**
 * 変換エンジンの抽象。UI と IME 本体はこの interface だけを見る。
 * v0.2 で Mozc を入れたとき、文節の操作、自動変換、学習の操作を足した。
 */
interface InputEngine : AutoCloseable {
    /** 実際に使っている辞書。Mozc を読めなかったときは [Converter.BUILTIN] */
    val converter: Converter

    fun inputKana(kana: String): EngineState
    fun inputAscii(text: String): EngineState
    fun toggleModifier(): EngineState
    fun backspace(): EngineState
    /** 読みの中で、カーソルを [by] 文字動かす。変換して見せているなら読みに戻す。変換中と、英語と判定した綴りでは動かさない */
    fun moveCaret(by: Int): EngineState

    /** 変換を始める。変換中なら、選んでいる文節の次の候補へ */
    fun nextCandidate(): EngineState
    /** 変換中に、選んでいる文節の前の候補へ */
    fun previousCandidate(): EngineState
    /** 変換中なら選んでいる文節を、そうでなければ全体を [form] にする */
    fun transliterate(form: Form): EngineState
    /** 変換をやめて読みに戻す。読みだけなら全部捨てる。変換し直していたのなら、元の文字列に戻す */
    fun cancel(): EngineState
    /** 変換中に、選ぶ文節を隣へ移す */
    fun focusSegment(forward: Boolean): EngineState
    /** 変換中に、選んでいる文節の区切りを1文字動かす */
    fun resizeSegment(longer: Boolean): EngineState
    /** 見えている文節を直接選ぶ。このあと [chooseCandidate] は、次へ進まずその文節にとどまる */
    fun focusSegmentAt(index: Int): EngineState
    /** [index] 番目の文節を読みで [size] 文字にし、次の文節との区切りを動かす。ほかの文節の表記は変えない */
    fun moveBoundary(index: Int, size: Int): EngineState
    /** [moveBoundary] をしたら、その2つの文節がどうなるか。動かせなければ空 */
    fun previewBoundary(index: Int, size: Int): List<Segment>
    /** [index] 番目の文節と次の文節をつなぐ */
    fun joinSegments(index: Int): EngineState
    /** [index] 番目の文節を、読みの [at] 文字目の後ろで2つに分ける */
    fun splitSegment(index: Int, at: Int): EngineState
    /** 区切りを直す前に戻す */
    fun undoSegments(): EngineState
    /** [EngineState.liveAfterMs] だけ待ってから呼ぶ */
    fun convertLive(): EngineState
    /** 変換中はその文節の候補を決めて次の文節へ。それ以外では全体をその候補で確定する */
    fun chooseCandidate(index: Int): EngineState
    fun commit(): EngineState
    /** 未確定を捨て、前後の文脈も忘れる */
    fun reset(): EngineState

    /** いまの変換の写し。自分で候補を選んだあとや、もう選び直したものなど、直さなくてよければ null */
    fun draft(): Draft?
    /** [Refiner] が選び直した表記に替える。写したあとで何かが変わっていたら、何もせず null */
    fun apply(draft: Draft, surfaces: List<String>): EngineState?

    /** 漢字かな交じりの [text] を読みに戻し、変換し直す。読みがわからなければ null */
    fun reconvert(text: String): EngineState?
    fun readingOf(text: String): String?
    /** 直前の操作が確定なら、学習を取り消し、確定する前の状態に戻す。それ以外では null */
    fun undoCommit(): EngineState?

    /** 登録した単語をまるごと入れ替え、受け付けた件数を返す。覚えておくのは呼ぶ側の役目 */
    fun setWords(words: List<UserWord>): Int
    fun setPhrases(phrases: List<Phrase>)
    /** 固定した候補をまるごと入れ替え、いま出ている候補にも当てはめる。覚えておくのは呼ぶ側の役目 */
    fun setPins(pins: List<Pin>): EngineState
    /** いま出ている [index] 番目の候補を、固定するときの読みと表記。固定できなければ null */
    fun pinOf(index: Int): Pin?
    /** いま出ている [index] 番目の候補を、学習した内容から消す */
    fun forgetCandidate(index: Int): EngineState

    /** 英字を直接打つときの、打ちかけの [word] の候補 */
    fun suggestEnglish(word: String): List<Candidate>
    /** 組み込みのローマ字表に [rules] を重ねる。前に渡したものは忘れる */
    fun setRomajiRules(rules: List<RomajiRule>)

    fun setLive(settings: LiveSettings)
    /** 濁点、半濁点、小さい字を省いた読みでも引くか(「かつこう」で「学校」)。初めは引かない */
    fun setLoose(isLoose: Boolean)
    /** true の間は、学習の記録も利用もしない */
    fun setPrivate(isPrivate: Boolean)
    /** 直前の操作が確定なら、その確定で学習した内容を取り消す */
    fun undoLearning(): Boolean
    /** 学習した内容をディスクへ書く */
    fun save()
    fun clearLearning()
}

/** ある時点の変換の写し。選び直している間も、入力は続けられる */
interface Draft {
    /** 計算の途中なら、やめさせる。どのスレッドから呼んでもよい */
    fun stop()
}

/** 文脈に合う表記を選び直す言語モデル。計算に時間がかかるので、画面とは別のスレッドで使う */
interface Refiner : AutoCloseable {
    /**
     * [draft] の文節ごとの表記。[context] は、入力先でカーソルの前にある文。
     * [limitMs] が過ぎるか [draft] を止めると、そこまでに選んだ分だけを替えて返す。
     */
    fun refine(draft: Draft, context: String, limitMs: Int): List<String>
}

enum class Converter { BUILTIN, MOZC }

/**
 * 読みを書き換える形。英字は、続けて選ぶたびに小文字、大文字、先頭だけ大文字と替わる。
 * [NEXT_KANA] は、ひらがな、カタカナ、半角カタカナの順に進む。
 */
enum class Form { HIRAGANA, KATAKANA, HALF_KATAKANA, FULL_ALPHABET, HALF_ALPHABET, NEXT_KANA }

enum class Language { JAPANESE, ENGLISH, UNDECIDED }

/** [LIVE] は自動で変換して見せている間、[CONVERTING] は文節ごとに候補を選んでいる間 */
enum class Phase { TYPING, LIVE, CONVERTING }

data class Candidate(
    val text: String,
    /** 「もしかして」。打った読みや綴りの間違いを直した語や、省いた濁点を補った語 */
    val isCorrection: Boolean = false,
    /** 先頭に固定してある */
    val isPinned: Boolean = false,
    /** 選んで覚えたので、消せる */
    val isLearned: Boolean = false,
    /** 読みを付けた定型文 */
    val isPhrase: Boolean = false,
)

/** 変換した文節の、読みと、いま選んでいる表記 */
data class Segment(val reading: String, val text: String)

/** [reading] を打ったとき、[text] をいつも先頭に出す */
data class Pin(val reading: String, val text: String)

/** 自分で登録した単語。[pos] は Mozc の品詞の名前。知らない名前は名詞とみなされる */
data class UserWord(val reading: String, val surface: String, val pos: String = "名詞")

/** 定型文。[reading] があれば、その読みを打ったときに先頭の候補になる。改行を含んでよい */
data class Phrase(val text: String, val reading: String = "")

/** 自動変換の設定。[minChars] は読みの文字数 */
data class LiveSettings(val enabled: Boolean = true, val delayMs: Int = 250, val minChars: Int = 3)

/** 1回の操作の結果。[committed] はこの操作で確定した分だけを持つ。 */
data class EngineState(
    val committed: String = "",
    val composing: String = "",
    val phase: Phase = Phase.TYPING,
    /** 選んでいる文節の、[composing] の中での範囲 */
    val focus: IntRange? = null,
    /** 変換して見せているときの、元の読み */
    val reading: String = "",
    val candidates: List<Candidate> = emptyList(),
    val selected: Int? = null,
    val language: Language = Language.UNDECIDED,
    /** 次の操作がないままこの時間が過ぎたら [InputEngine.convertLive] を呼ぶ */
    val liveAfterMs: Long? = null,
    /** [Refiner] が選び直した表記が入っている */
    val isRefined: Boolean = false,
    /** 変換した文節。続きを打っている間と、変換していない間は空 */
    val segments: List<Segment> = emptyList(),
    /** [InputEngine.undoSegments] で、区切りを直す前に戻せる */
    val canUndoSegments: Boolean = false,
    /** 読みの途中へ動かしたカーソルの、[composing] の中での位置。末尾なら null */
    val caret: Int? = null,
)
