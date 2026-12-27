package app.kanae.ui

/** キーを操作した結果。UI はこれを出すだけで、文字の解釈はしない。 */
sealed interface KeyAction {
    /** フリックで決まったかな */
    data class Kana(val text: String) : KeyAction
    /** 英字の1文字(QWERTY か英字の12キー)。ローマ字として扱うかは受け手が決める */
    data class Character(val text: String) : KeyAction
    data class MoveCursor(val direction: Direction) : KeyAction
    /** 変換中に、選ぶ文節を隣へ移す */
    data class FocusSegment(val forward: Boolean) : KeyAction
    /** 変換中に、選んでいる文節の区切りを1文字動かす */
    data class ResizeSegment(val longer: Boolean) : KeyAction
    data class ChooseCandidate(val index: Int) : KeyAction
    /** 候補を先頭に固定する。固定してあれば、やめる */
    data class PinCandidate(val index: Int) : KeyAction
    /** 候補を、学習した内容から消す */
    data class ForgetCandidate(val index: Int) : KeyAction
    /** ケータイ打ちで、直前に打った1文字を [next] に替える */
    data class Retype(val next: KeyAction) : KeyAction
    data object Modifier : KeyAction
    data object Backspace : KeyAction
    /** 文節か単語をひとまとまり消す */
    data object DeleteWord : KeyAction
    data object Enter : KeyAction
    data object Space : KeyAction
    data object ToggleLanguage : KeyAction
    data object ToggleSplit : KeyAction
    /** スマートフォンで、いまの言語の配列を12キーと QWERTY の間で切り替える */
    data object ToggleQwerty : KeyAction
    data object Shift : KeyAction
    data class ShowPane(val pane: Pane) : KeyAction
    /** 変換を通さず、そのまま入れる。未確定の文字があれば先に確定する */
    data class Literal(val text: String) : KeyAction
    /** 絵文字・顔文字・記号の一覧から選んだもの。最近使ったものとして覚える */
    data class Symbol(val text: String) : KeyAction
    data class SetHand(val hand: Hand) : KeyAction
    data object OpenSettings : KeyAction
    /** 直前の確定を、確定する前の状態に戻す */
    data object UndoCommit : KeyAction
    /** 選んでいる範囲を変換し直す */
    data object Reconvert : KeyAction
    /** 選んでいる範囲を単語として登録する画面を開く */
    data object RegisterWord : KeyAction
    /** 単語と定型文の画面を開く */
    data object OpenDictionary : KeyAction
    /** コピーした文を定型文にする */
    data class KeepClip(val text: String) : KeyAction
    data class ForgetClip(val text: String) : KeyAction
    /** タブレットで、キーボードを浮かせて動かせるようにするか、下に戻す */
    data object ToggleFloating : KeyAction
    /** 外付けキーボードをつないでいる間も、画面のキーを出すか */
    data object ToggleKeys : KeyAction
    data class SetCenter(val center: SplitCenter) : KeyAction
}

enum class Direction { LEFT, UP, RIGHT, DOWN }

enum class KeyboardLayout { FLICK_KANA, FLICK_LATIN, FULL_QWERTY, SPLIT_QWERTY }

/** キーボードの本体に出すもの。[SYMBOLS] は絵文字・顔文字・記号、[CLIPS] はコピーした文と定型文の一覧 */
enum class Pane { LETTERS, NUMBERS, SYMBOLS, CLIPS }

/** 分割配列の中央に置くもの */
enum class SplitCenter { ARROWS, NUMBERS, CLIPS }

/** 数字だけを受け取る欄の種類。欄に合う字だけをテンキーに置く */
enum class Keypad { NUMBER, PHONE }

/** [ONCE] は次の1文字だけ大文字にする */
enum class Shift { OFF, ONCE, LOCKED }

/** 改行キーを押したときに、入力先のアプリがすること */
enum class EnterKind(val label: String) {
    NEWLINE("改行"),
    GO("移動"),
    SEARCH("検索"),
    SEND("送信"),
    NEXT("次へ"),
    DONE("完了"),
    PREVIOUS("前へ"),
}

data class CandidateItem(
    val text: String,
    /** 「もしかして」を添える */
    val isCorrection: Boolean = false,
    val isPinned: Boolean = false,
    /** 長押しで、先頭に固定できる */
    val canPin: Boolean = false,
    /** 長押しで、学習から消せる */
    val canForget: Boolean = false,
)

/** いまの変換の様子。候補バーの端に小さく出す */
enum class ConversionStatus(val label: String) {
    TYPING("入力中"),
    MOZC("Mozc 変換"),
    /** 端末の中の言語モデルが、文脈に合うかを見ている */
    REFINING("AI 補正中"),
    REFINED("AI 適用済み"),
    /** Mozc を読めず、組み込みの小さな辞書で動いている */
    BUILTIN("仮辞書"),
}

/** 画面に出すものすべて。これが同じなら同じ画面になる。 */
data class KeyboardUiState(
    val layout: KeyboardLayout = KeyboardLayout.FLICK_KANA,
    val isTablet: Boolean = false,
    val isJapanese: Boolean = true,
    /** パスワード欄などでは QWERTY だけを使い、かなへ切り替えられず候補も出さない */
    val isDirectInput: Boolean = false,
    val pane: Pane = Pane.LETTERS,
    /** 数字の欄でテンキーを使うなら、その種類 */
    val keypad: Keypad? = null,
    val shift: Shift = Shift.OFF,
    val enter: EnterKind = EnterKind.NEWLINE,
    val isComposing: Boolean = false,
    /** 文節ごとに候補を選んでいる。矢印と空白キーの左右スワイプが文節の操作に変わる */
    val isConverting: Boolean = false,
    val candidates: List<CandidateItem> = emptyList(),
    val selected: Int? = null,
    /** 変換して見せているときの、元の読み */
    val reading: String = "",
    val status: ConversionStatus? = null,
    /** 新しいものが先 */
    val recentSymbols: List<String> = emptyList(),
    /** 直前の操作が確定で、まだ取り消せる */
    val canUndoCommit: Boolean = false,
    /** 入力先で範囲を選んでいて、変換し直しや登録ができる */
    val hasSelection: Boolean = false,
    /** 新しいものが先 */
    val clips: List<String> = emptyList(),
    val phrases: List<String> = emptyList(),
    val center: SplitCenter = SplitCenter.ARROWS,
    /** タブレットなら、浮かせられる。浮かせている間は [isTablet] が false で、スマートフォンの配列になる */
    val canFloat: Boolean = false,
    val isFloating: Boolean = false,
    /** 外付けキーボードで打っていて、画面のキーは要らない */
    val hasHardware: Boolean = false,
    /** キーを出さず、候補バーだけにする */
    val isBarOnly: Boolean = false,
    /** この番号の候補から、数字キーで選べる印を付ける */
    val numberedFrom: Int? = null,
) {
    val isFlick get() = layout == KeyboardLayout.FLICK_KANA || layout == KeyboardLayout.FLICK_LATIN
}

/** 読み上げと試験に使う名前。未確定の文字があるときは、アプリの動作ではなく確定になる */
internal val KeyboardUiState.enterDescription get() = if (isComposing) "確定" else enter.label

/** 左右の矢印キーの動き。変換中は、カーソルではなく文節の区切りを動かす */
internal fun horizontalArrow(direction: Direction, isConverting: Boolean): KeyAction =
    if (isConverting) KeyAction.ResizeSegment(longer = direction == Direction.RIGHT) else KeyAction.MoveCursor(direction)

internal fun horizontalArrowDescription(direction: Direction, isConverting: Boolean) = when {
    isConverting -> if (direction == Direction.RIGHT) "文節を長く" else "文節を短く"
    else -> if (direction == Direction.RIGHT) "カーソルを右へ" else "カーソルを左へ"
}
