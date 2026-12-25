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

    /** 変換を始める。変換中なら、選んでいる文節の次の候補へ */
    fun nextCandidate(): EngineState
    /** 変換中に、選ぶ文節を隣へ移す */
    fun focusSegment(forward: Boolean): EngineState
    /** 変換中に、選んでいる文節の区切りを1文字動かす */
    fun resizeSegment(longer: Boolean): EngineState
    /** [EngineState.liveAfterMs] だけ待ってから呼ぶ */
    fun convertLive(): EngineState
    /** 変換中はその文節の候補を決めて次の文節へ。それ以外では全体をその候補で確定する */
    fun chooseCandidate(index: Int): EngineState
    fun commit(): EngineState
    /** 未確定を捨て、前後の文脈も忘れる */
    fun reset(): EngineState

    fun setLive(settings: LiveSettings)
    /** true の間は、学習の記録も利用もしない */
    fun setPrivate(isPrivate: Boolean)
    /** 直前の操作が確定なら、その確定で学習した内容を取り消す */
    fun undoLearning(): Boolean
    /** 学習した内容をディスクへ書く */
    fun save()
    fun clearLearning()
}

enum class Converter { BUILTIN, MOZC }

enum class Language { JAPANESE, ENGLISH, UNDECIDED }

/** [LIVE] は自動で変換して見せている間、[CONVERTING] は文節ごとに候補を選んでいる間 */
enum class Phase { TYPING, LIVE, CONVERTING }

/** [isCorrection] は「もしかして」。打った読みや綴りの間違いを直した語 */
data class Candidate(val text: String, val isCorrection: Boolean = false)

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
)
