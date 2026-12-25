package app.kanae.ui

/** キーを操作した結果。UI はこれを出すだけで、文字の解釈はしない。 */
sealed interface KeyAction {
    /** フリックで決まったかな */
    data class Kana(val text: String) : KeyAction
    /** 英字の1文字(QWERTY か英字の12キー)。ローマ字として扱うかは受け手が決める */
    data class Character(val text: String) : KeyAction
    data class MoveCursor(val direction: Direction) : KeyAction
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

/** 画面に出すものすべて。これが同じなら同じ画面になる。 */
data class KeyboardUiState(
    val layout: KeyboardLayout = KeyboardLayout.FLICK_KANA,
    val isTablet: Boolean = false,
    val isJapanese: Boolean = true,
    /** パスワード欄などでは QWERTY だけを使い、かなへ切り替えられず候補も出さない */
    val isDirectInput: Boolean = false,
    val isComposing: Boolean = false,
    val candidates: List<String> = emptyList(),
    val selected: Int? = null,
)
