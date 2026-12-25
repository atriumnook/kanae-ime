package app.kanae.ui

enum class KeyStyle { CHARACTER, FUNCTION, ACCENT }

/** QWERTY の1キー。[action] が null なら画面内だけの切り替えか、空き。 */
data class KeySpec(
    val label: String,
    val action: KeyAction?,
    val weight: Float = 1f,
    val style: KeyStyle = KeyStyle.CHARACTER,
    val local: LocalAction? = null,
    val description: String = label,
    /** あれば [label] の代わりに描く */
    val icon: KeyIcon? = null,
    /** 押し続けると入る字 */
    val hold: String? = null,
)

enum class LocalAction { SYMBOLS }

/** 分割配列では [right] に右手側が入る。フルでは [left] だけを使う。 */
data class QwertyRow(
    val left: List<KeySpec>,
    val center: List<KeySpec> = emptyList(),
    val right: List<KeySpec> = emptyList(),
)

internal const val DELETE_KEY = "削除"
internal const val LANGUAGE_KEY = "日本語と英字の切り替え"
private const val DIGITS = "1234567890"
private val SYMBOLS = listOf("@#$%&-+()/", "*\"':;!?=_~", "\\|<>{}[]^`")
/** 英字のキーを押し続けると入る記号。並びを変えても、場所は変わらない */
private val HOLDS = listOf("%\\|=[]<>{}", "@#$&_-+()^", "*\"':;!?~`")

fun qwertyRows(state: KeyboardUiState, symbols: Boolean, letters: LetterLayout = LetterLayout.QWERTY): List<QwertyRow> {
    val split = state.layout == KeyboardLayout.SPLIT_QWERTY
    val backspace = function("", KeyAction.Backspace, DELETE_KEY, 1.5f, KeyIcon.BACKSPACE)

    val center = centerRows(state)
    val digits = row(DIGITS.keys(), split)
    val body = if (symbols) {
        listOf(
            row(SYMBOLS[0].keys(), split, center[0]),
            row(SYMBOLS[1].keys(), split, center[1]),
            row(SYMBOLS[2].keys() + backspace, split, center[2]),
        )
    } else {
        val shiftKey = KeySpec("", KeyAction.Shift, 1.5f, state.shift.style, description = state.shift.description, icon = state.shift.icon)
        val rows = letters.onScreen.mapIndexed { i, row ->
            row.map { if (state.shift == Shift.OFF) it else LetterLayout.shifted(it) }.joinToString("").keys(HOLDS[i])
        }
        listOf(
            row(rows[0].centered(), split, center[0]),
            row(rows[1].centered(), split, center[1]),
            row(listOf(shiftKey) + rows[2] + backspace, split, center[2]),
        )
    }
    return listOf(digits) + body + bottomRow(state, symbols, split)
}

private fun bottomRow(state: KeyboardUiState, symbols: Boolean, split: Boolean): QwertyRow {
    val start = buildList {
        if (!state.isDirectInput) {
            add(function("", KeyAction.ToggleLanguage, LANGUAGE_KEY, icon = KeyIcon.GLOBE))
            if (!state.isTablet) add(function("", KeyAction.ToggleQwerty, "12キーに切り替え", icon = KeyIcon.TWELVE_KEYS))
        }
        if (state.keypad != null && !state.isTablet) add(function("123", KeyAction.ShowPane(Pane.NUMBERS), "テンキーに切り替え", 1.2f))
        add(KeySpec(if (symbols) "abc" else "記号", null, 1.2f, KeyStyle.FUNCTION, LocalAction.SYMBOLS))
    }
    // 日本語でも英字でも同じ見た目なので、いまの言語をここに出す
    val space = KeySpec(
        when {
            state.isDirectInput -> "空白"
            state.isJapanese -> "日本語"
            else -> "English"
        },
        KeyAction.Space,
        3f,
    )
    val enterLabel = state.enterLabel
    val enter = KeySpec(
        enterLabel.orEmpty(), KeyAction.Enter, 1.6f, KeyStyle.ACCENT,
        description = state.enterDescription, icon = KeyIcon.ENTER.takeIf { enterLabel == null },
    )
    val punctuation = ",.".keys("/?")
    if (split) {
        val toFull = function("全面", KeyAction.ToggleSplit, "フル配列に切り替え", 1.2f)
        return QwertyRow(start + space, centerRows(state).last(), listOf(space) + punctuation + toFull + enter)
    }
    val end = buildList {
        addAll(punctuation)
        if (state.isTablet) {
            Direction.entries.forEach { add(arrow(it, state.isConverting)) }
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

private fun String.keys(holds: String = "") =
    mapIndexed { i, c -> KeySpec(c.toString(), KeyAction.Character(c.toString()), hold = holds.getOrNull(i)?.toString()) }

/** 10個に足りない分を、両端のすき間にする */
private fun List<KeySpec>.centered() = if (size >= COLUMNS) this else KeySpec("", null, (COLUMNS - size) / 2f).let { listOf(it) + this + it }
private const val COLUMNS = 10
private fun function(label: String, action: KeyAction, description: String, weight: Float = 1f, icon: KeyIcon? = null) =
    KeySpec(label, action, weight, KeyStyle.FUNCTION, description = description, icon = icon)

internal val Shift.style get() = if (this == Shift.OFF) KeyStyle.FUNCTION else KeyStyle.ACCENT
internal val Shift.icon get() = if (this == Shift.LOCKED) KeyIcon.SHIFT_LOCK else KeyIcon.SHIFT
internal val Shift.description get() = if (this == Shift.LOCKED) "シフトの固定を解除" else "シフト"

/** 改行キーに書く字。ただの改行なら絵にするので null */
internal val KeyboardUiState.enterLabel get() = enterDescription.takeIf { isComposing || enter != EnterKind.NEWLINE }

/** 分割した中央の、数字の行を除く4行。一覧はキーではないので空 */
private fun centerRows(state: KeyboardUiState): List<List<KeySpec>> = when (state.shownCenter) {
    SplitCenter.ARROWS -> listOf(emptyList(), listOf(arrow(Direction.UP)), horizontalArrows(state), listOf(arrow(Direction.DOWN)))
    SplitCenter.NUMBERS -> listOf("789", "456", "123", "0.-").map { it.keys() }
    SplitCenter.CLIPS -> List(4) { emptyList() }
}

/** パスワード欄などでは、コピーした文を見せない */
internal val KeyboardUiState.shownCenter get() = if (isDirectInput && center == SplitCenter.CLIPS) SplitCenter.ARROWS else center

private fun horizontalArrows(state: KeyboardUiState) =
    listOf(arrow(Direction.LEFT, state.isConverting), arrow(Direction.RIGHT, state.isConverting))
private fun arrow(d: Direction, isConverting: Boolean = false) = when (d) {
    Direction.LEFT -> function("←", horizontalArrow(d, isConverting), horizontalArrowDescription(d, isConverting))
    Direction.UP -> function("↑", KeyAction.MoveCursor(d), "カーソルを上へ")
    Direction.RIGHT -> function("→", horizontalArrow(d, isConverting), horizontalArrowDescription(d, isConverting))
    Direction.DOWN -> function("↓", KeyAction.MoveCursor(d), "カーソルを下へ")
}
