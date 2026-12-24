package app.kanae.ui

enum class KeyStyle { CHARACTER, FUNCTION, ACCENT }

/** QWERTY の1キー。[action] が null なら Shift などの画面内だけの切り替えか、空き。 */
data class KeySpec(
    val label: String,
    val action: KeyAction?,
    val weight: Float = 1f,
    val style: KeyStyle = KeyStyle.CHARACTER,
    val local: LocalAction? = null,
    val description: String = label,
)

enum class LocalAction { SHIFT, SYMBOLS }

/** 分割配列では [right] に右手側が入る。フルでは [left] だけを使う。 */
data class QwertyRow(
    val left: List<KeySpec>,
    val center: List<KeySpec> = emptyList(),
    val right: List<KeySpec> = emptyList(),
)

private const val DIGITS = "1234567890"
private val LETTERS = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
private val SYMBOLS = listOf("@#$%&-+()/", "*\"':;!?=_~", "\\|<>{}[]^`")

fun qwertyRows(state: KeyboardUiState, shift: Boolean, symbols: Boolean): List<QwertyRow> {
    val split = state.layout == KeyboardLayout.SPLIT_QWERTY
    val backspace = function("⌫", KeyAction.Backspace, "削除", 1.5f)

    val digits = row(DIGITS.keys(), split)
    val body = if (symbols) {
        listOf(
            row(SYMBOLS[0].keys(), split),
            row(SYMBOLS[1].keys(), split, center = listOf(arrow(Direction.UP))),
            row(SYMBOLS[2].keys() + backspace, split, center = horizontalArrows()),
        )
    } else {
        val shiftKey = KeySpec("⇧", null, 1.5f, if (shift) KeyStyle.ACCENT else KeyStyle.FUNCTION, LocalAction.SHIFT, "シフト")
        val letters = LETTERS.map { r -> (if (shift) r.uppercase() else r).keys() }
        listOf(
            row(letters[0], split),
            row(listOf(gap()) + letters[1] + gap(), split, center = listOf(arrow(Direction.UP))),
            row(listOf(shiftKey) + letters[2] + backspace, split, center = horizontalArrows()),
        )
    }
    return listOf(digits) + body + bottomRow(state, symbols, split)
}

private fun bottomRow(state: KeyboardUiState, symbols: Boolean, split: Boolean): QwertyRow {
    val start = buildList {
        add(function("🌐", KeyAction.SwitchInputMethod, "キーボードの切り替え"))
        if (!state.isDirectInput) add(function(if (state.isJapanese) "A" else "あ", KeyAction.ToggleLanguage, "日本語と英字の切り替え"))
        add(KeySpec(if (symbols) "abc" else "記号", null, 1.2f, KeyStyle.FUNCTION, LocalAction.SYMBOLS))
    }
    val space = KeySpec("空白", KeyAction.Space, 3f)
    val enter = KeySpec("⏎", KeyAction.Enter, 1.6f, KeyStyle.ACCENT, description = "改行・確定")
    val punctuation = ",.".keys()
    if (split) {
        val toFull = function("全面", KeyAction.ToggleSplit, "フル配列に切り替え", 1.2f)
        return QwertyRow(start + space, listOf(arrow(Direction.DOWN)), listOf(space) + punctuation + toFull + enter)
    }
    val end = buildList {
        addAll(punctuation)
        if (state.isTablet) {
            Direction.entries.forEach { add(arrow(it)) }
            add(function("分割", KeyAction.ToggleSplit, "分割配列に切り替え", 1.2f))
        }
        add(enter)
    }
    return QwertyRow(start + space.copy(weight = 4f) + end)
}

/** 分割時は、キーの重さが左右でほぼ半分になる所で切る */
private fun row(keys: List<KeySpec>, split: Boolean, center: List<KeySpec> = emptyList()): QwertyRow {
    if (!split) return QwertyRow(keys)
    val half = keys.sumOf { it.weight.toDouble() } / 2
    var sum = 0.0
    val cut = keys.indexOfFirst { sum += it.weight; sum >= half } + 1
    return QwertyRow(keys.take(cut), center, keys.drop(cut))
}

private fun String.keys() = map { KeySpec(it.toString(), KeyAction.Character(it.toString())) }
private fun gap() = KeySpec("", null, 0.5f)
private fun function(label: String, action: KeyAction, description: String, weight: Float = 1f) =
    KeySpec(label, action, weight, KeyStyle.FUNCTION, description = description)
private fun horizontalArrows() = listOf(arrow(Direction.LEFT), arrow(Direction.RIGHT))
private fun arrow(d: Direction) = when (d) {
    Direction.LEFT -> function("←", KeyAction.MoveCursor(d), "カーソルを左へ")
    Direction.UP -> function("↑", KeyAction.MoveCursor(d), "カーソルを上へ")
    Direction.RIGHT -> function("→", KeyAction.MoveCursor(d), "カーソルを右へ")
    Direction.DOWN -> function("↓", KeyAction.MoveCursor(d), "カーソルを下へ")
}
