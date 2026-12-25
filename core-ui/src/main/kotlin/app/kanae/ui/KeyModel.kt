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
    data object Modifier : KeyAction
    data object Backspace : KeyAction
    data object Enter : KeyAction
    data object Space : KeyAction
    data object ToggleLanguage : KeyAction
    data object ToggleSplit : KeyAction
    /** スマートフォンで、いまの言語の配列を12キーと QWERTY の間で切り替える */
    data object ToggleQwerty : KeyAction
}

enum class Direction { LEFT, UP, RIGHT, DOWN }

enum class KeyboardLayout { FLICK_KANA, FLICK_LATIN, FULL_QWERTY, SPLIT_QWERTY }

/** [isCorrection] なら「もしかして」を添える */
data class CandidateItem(val text: String, val isCorrection: Boolean = false)

/** いまの変換の様子。候補バーの端に小さく出す */
enum class ConversionStatus(val label: String) {
    TYPING("入力中"),
    MOZC("Mozc 変換"),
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
    val isComposing: Boolean = false,
    /** 文節ごとに候補を選んでいる。矢印と空白キーの左右スワイプが文節の操作に変わる */
    val isConverting: Boolean = false,
    val candidates: List<CandidateItem> = emptyList(),
    val selected: Int? = null,
    /** 変換して見せているときの、元の読み */
    val reading: String = "",
    val status: ConversionStatus? = null,
)

/** 左右の矢印キーの動き。変換中は、カーソルではなく文節の区切りを動かす */
internal fun horizontalArrow(direction: Direction, isConverting: Boolean): KeyAction =
    if (isConverting) KeyAction.ResizeSegment(longer = direction == Direction.RIGHT) else KeyAction.MoveCursor(direction)

internal fun horizontalArrowDescription(direction: Direction, isConverting: Boolean) = when {
    isConverting -> if (direction == Direction.RIGHT) "文節を長く" else "文節を短く"
    else -> if (direction == Direction.RIGHT) "カーソルを右へ" else "カーソルを左へ"
}
