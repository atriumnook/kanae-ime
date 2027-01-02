package app.kanae.ui

/** キーを操作した結果。UI はこれを出すだけで、文字の解釈はしない。 */
sealed interface KeyAction {
    /** フリックで決まったかな */
    data class Kana(val text: String) : KeyAction
    /** 英字の1文字(QWERTY か英字の12キー)。ローマ字として扱うかは受け手が決める */
    data class Character(val text: String) : KeyAction
    /** [staysInField] なら、欄の端まで来ても、ほかの欄やボタンへ移らない */
    data class MoveCursor(val direction: Direction, val staysInField: Boolean = false) : KeyAction
    /** 変換中に、選ぶ文節を隣へ移す */
    data class FocusSegment(val forward: Boolean) : KeyAction
    /** 変換中に、選んでいる文節の区切りを1文字動かす */
    data class ResizeSegment(val longer: Boolean) : KeyAction
    /** 文節を押して選ぶ */
    data class FocusSegmentAt(val index: Int) : KeyAction
    /** [index] 番目の文節と次の文節の区切りを押して、つなぐ */
    data class JoinSegments(val index: Int) : KeyAction
    /** 区切りを引いている間、いま離したら [index] 番目の文節が読みで [size] 文字になるところを見せる */
    data class PreviewBoundary(val index: Int, val size: Int) : KeyAction
    /** 引いていた区切りを、その位置で離した */
    data class MoveBoundary(val index: Int, val size: Int) : KeyAction
    /** 引いていた区切りを、元の位置に戻して離したか、ほかの操作に指を取られた */
    data object KeepBoundary : KeyAction
    /** 分ける所を選べるように、文節を1文字ずつ開く */
    data class OpenSegment(val index: Int) : KeyAction
    data object CloseSegment : KeyAction
    /** [index] 番目の文節を、読みの [at] 文字目の後ろで分ける */
    data class SplitSegment(val index: Int, val at: Int) : KeyAction
    /** 区切りを直す前に戻す */
    data object UndoSegments : KeyAction
    data class ChooseCandidate(val index: Int) : KeyAction
    /** 候補を先頭に固定する。固定してあれば、やめる */
    data class PinCandidate(val index: Int) : KeyAction
    /** 候補を、学習した内容から消す */
    data class ForgetCandidate(val index: Int) : KeyAction
    /** ケータイ打ちで、直前に打った1文字を [next] に替える */
    data class Retype(val next: KeyAction) : KeyAction
    data object Modifier : KeyAction
    /** 変換中に、前の候補へ戻る */
    data object PreviousCandidate : KeyAction
    /** 未確定の文字を、全部カタカナにする */
    data object Katakana : KeyAction
    /** 変換をやめて読みに戻す */
    data object BackToReading : KeyAction
    /** 12キーのまま、日本語、英字、数字の順に替える。数字のキーがいつも出ているタブレットでは日本語と英字、パスワード欄では英字と数字 */
    data object NextKind : KeyAction
    data object Backspace : KeyAction
    /** 文節か単語をひとまとまり消す */
    data object DeleteWord : KeyAction
    data object Enter : KeyAction
    data object Space : KeyAction
    data object ToggleLanguage : KeyAction
    /** 地球儀。12キーなら英語の QWERTY との行き来、QWERTY なら日本語と英字の切り替え */
    data object SwitchKeyboard : KeyAction
    data object ToggleSplit : KeyAction
    /** ふだん使う配列を、12キーと QWERTY の間で替える */
    data object ToggleQwerty : KeyAction
    data object Shift : KeyAction
    /** シフトを固定するか、固定をやめる */
    data object ShiftLock : KeyAction
    data object Tab : KeyAction
    data class ShowPane(val pane: Pane) : KeyAction
    /** 変換を通さず、そのまま入れる。未確定の文字があれば先に確定する */
    data class Literal(val text: String) : KeyAction
    /** 絵文字・顔文字・記号の一覧から選んだもの。最近使ったものとして覚える */
    data class Symbol(val text: String) : KeyAction
    data class SetHand(val hand: Hand) : KeyAction
    /** タブレットの12キーを、机に置いて打つ形と、両手で持って打つ形の間で替える */
    data object ToggleHold : KeyAction
    /** ツールバーに置くものを替える */
    data class SetTools(val tools: List<Tool>) : KeyAction
    data object OpenSettings : KeyAction
    /** 設定のテーマの所を開く */
    data object OpenTheme : KeyAction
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

/** [WIDE_QWERTY] は、横に置いたタブレットの、PC と同じ並びの QWERTY */
enum class KeyboardLayout { FLICK_KANA, FLICK_LATIN, FULL_QWERTY, WIDE_QWERTY, SPLIT_QWERTY }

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

data class SegmentItem(val reading: String, val text: String)

/** 区切りを引いている間に見せる、[index] 番目と次の文節 */
data class BoundaryPreview(val index: Int, val left: SegmentItem, val right: SegmentItem)

/** いまの変換の様子 */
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
    /** パスワード欄など。英字の配列を使い、かなへ切り替えられず候補も出さない */
    val isDirectInput: Boolean = false,
    /** 数字か電話番号だけを受け取る欄 */
    val isNumberField: Boolean = false,
    /** ふだんの配列が QWERTY。12キーから地球儀で英語の QWERTY に替えている間は false */
    val usesQwerty: Boolean = false,
    val pane: Pane = Pane.LETTERS,
    /** 数字の欄でテンキーを使うなら、その種類 */
    val keypad: Keypad? = null,
    val shift: Shift = Shift.OFF,
    /** 文頭なので自動で大文字にしている。数字や記号は替えない */
    val isAutoShift: Boolean = false,
    val enter: EnterKind = EnterKind.NEWLINE,
    val isComposing: Boolean = false,
    /** 文節ごとに候補を選んでいる。矢印と空白キーの左右スワイプが文節の操作に変わる */
    val isConverting: Boolean = false,
    val candidates: List<CandidateItem> = emptyList(),
    val selected: Int? = null,
    /** 変換した文節。まだ変換していなければ空 */
    val segments: List<SegmentItem> = emptyList(),
    val focusedSegment: Int? = null,
    /** 1文字ずつ開いている文節 */
    val openedSegment: Int? = null,
    val preview: BoundaryPreview? = null,
    val canUndoSegments: Boolean = false,
    /** 未確定の文字の読み */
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
    /** 入力欄が替わるたびに増える。開いていたツールの一覧などを閉じる */
    val field: Int = 0,
) {
    /** 12キーと QWERTY を切り替えられる。数字だけの欄では、テンキーがあるので要らない */
    val canToggleLayout get() = !isBarOnly && !isNumberField
    /** 地球儀で替わる先がある。英字しか打てない欄では、12キーと QWERTY の行き来にだけ使う */
    val hasGlobe get() = !isNumberField && !(isDirectInput && usesQwerty)
    val isFlick get() = layout == KeyboardLayout.FLICK_KANA || layout == KeyboardLayout.FLICK_LATIN
    /** タブレットの幅で出している12キー */
    val isTabletPad get() = isTablet && !isBarOnly && (isFlick || pane == Pane.NUMBERS)
    /** 左上に「確定を取り消す」のキーがある */
    val hasUndoKey get() = !isBarOnly && !isDirectInput && (isFlick || pane == Pane.NUMBERS)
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
