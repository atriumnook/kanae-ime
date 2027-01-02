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

/** 分割配列では [right] に右手側が入る。それ以外では [left] だけを使う。[height] は標準のキーの高さに対する割合。 */
data class QwertyRow(
    val left: List<KeySpec>,
    val center: List<KeySpec> = emptyList(),
    val right: List<KeySpec> = emptyList(),
    val height: Float = 1f,
)

internal const val DELETE_KEY = "削除"
internal const val LANGUAGE_KEY = "日本語と英字の切り替え"
private const val DIGITS = "1234567890"
private val SYMBOLS = listOf("@#$%&-+()/", "*\"':;!?=_~", "\\|<>{}[]^`")
/** 英字のキーを押し続けると入る記号。並びを変えても、場所は変わらない */
private val HOLDS = listOf("%\\|=[]<>{}", "@#$&_-+()^", "*\"':;!?~`")
/** 日本語のときに入る字。ローマ字の表と同じ */
private val JAPANESE = mapOf('-' to 'ー', ',' to '、', '.' to '。', '[' to '「', ']' to '」', '~' to '〜', '?' to '？', '!' to '！')

/** PC と同じ並びでは、キーを19mm四方に近づける。数字の段は低くして、全体の高さを抑える */
private const val WIDE_ROW = 60f / 54
private const val WIDE_DIGITS_ROW = 46f / 54

/** キーボードの高さ。標準のキーの何段分か */
internal val KeyboardUiState.rowsHeight
    get() = when {
        isFlick || pane == Pane.NUMBERS -> 4f
        layout == KeyboardLayout.WIDE_QWERTY -> WIDE_DIGITS_ROW + WIDE_ROW * 4
        else -> 5f
    }

fun qwertyRows(state: KeyboardUiState, symbols: Boolean, letters: LetterLayout = LetterLayout.QWERTY): List<QwertyRow> = when {
    state.layout == KeyboardLayout.WIDE_QWERTY -> wideRows(state, symbols, letters)
    state.layout == KeyboardLayout.SPLIT_QWERTY -> splitRows(state, symbols, letters)
    state.isTablet -> portraitRows(state, symbols, letters)
    else -> phoneRows(state, symbols, letters)
}

private fun phoneRows(state: KeyboardUiState, symbols: Boolean, letters: LetterLayout): List<QwertyRow> {
    val body = if (symbols) SYMBOLS.map { it.keys() } else letters.onScreen.mapIndexed { i, row ->
        row.map { if (state.shift == Shift.OFF) it else LetterLayout.shifted(it) }.joinToString("").keys(HOLDS[i])
    }
    val start = buildList {
        if (!state.isDirectInput) add(globe(1f))
        if (state.canToggleLayout) {
            add(function("", KeyAction.ToggleQwerty, "12キーに切り替え", icon = KeyIcon.TWELVE_KEYS))
        }
        if (state.keypad != null) add(keypadKey(1.2f))
        add(symbolsKey(symbols, 1.2f))
    }
    val bottom = start + state.space(4f) + ",.".keys("/?") + state.enterKey(1.6f)
    return listOf(DIGITS.keys(), body[0].centered(), body[1].centered(), state.edited(body[2], symbols), bottom).map { QwertyRow(it) }
}

/** 縦に持ったタブレット */
private fun portraitRows(state: KeyboardUiState, symbols: Boolean, letters: LetterLayout): List<QwertyRow> {
    val body = state.bodyRows(symbols, letters)
    val start = listOfNotNull(
        if (state.isDirectInput) null else globe(1f),
        if (state.keypad == null) null else keypadKey(1.2f),
        symbolsKey(symbols, 1.2f),
    )
    val bottom = start + state.space(5.4f - start.width) + state.punctuation() + Direction.entries.map { arrow(it, state.isConverting) } + state.enterKey(1.6f)
    return listOf(DIGITS.map(state::plain), body[0].centered(), body[1].centered(), state.edited(body[2], symbols), bottom).map { QwertyRow(it) }
}

/** 横に置いて両手の10本の指で打つ。PC のキーボードと同じ場所に同じキーを置く */
private fun wideRows(state: KeyboardUiState, symbols: Boolean, letters: LetterLayout): List<QwertyRow> {
    val body = if (symbols) SYMBOLS.map { it.map(state::plain) } else letters.rows.mapIndexed { i, row ->
        // 記号は専用のキーかシフトで打てるので、長押しは英字のキーだけ
        row.mapIndexed { column, c -> state.typed(c, HOLDS[i].getOrNull(column)?.takeIf { c in 'a'..'z' }) }
    }
    val locked = state.shift == Shift.LOCKED
    val lock = KeySpec(
        "シフト固定", KeyAction.ShiftLock, 1.75f, if (locked) KeyStyle.ACCENT else KeyStyle.FUNCTION,
        description = if (locked) "シフト固定をオフ" else "シフト固定",
    )
    val start = listOfNotNull(
        symbolsKey(symbols, 1.5f),
        if (state.isDirectInput) null else globe(1.25f),
        if (state.keypad == null) null else keypadKey(1.25f),
    )
    val arrows = listOf(Direction.LEFT, Direction.UP, Direction.DOWN, Direction.RIGHT).map { arrow(it, state.isConverting) }
    return listOf(
        QwertyRow("`$DIGITS-".map { state.typed(it) } + backspace(2f), height = WIDE_DIGITS_ROW),
        QwertyRow(listOf(function("Tab", KeyAction.Tab, "Tab", 1.5f)) + body[0] + state.typed('[') + state.typed(']').copy(weight = 1.5f), height = WIDE_ROW),
        QwertyRow(listOf(lock) + body[1] + state.enterKey(2.25f), height = WIDE_ROW),
        QwertyRow(listOf(state.shiftKey(2.25f)) + body[2] + state.shiftKey(1.75f), height = WIDE_ROW),
        QwertyRow(start + state.space(10f - start.width) + arrows, height = WIDE_ROW),
    )
}

/** 両手で持って親指で打つ。左右は [SPLIT_UNITS] 個分の幅で、届かない中央の側にすき間を空ける */
private fun splitRows(state: KeyboardUiState, symbols: Boolean, letters: LetterLayout): List<QwertyRow> {
    val body = state.bodyRows(symbols, letters)
    val center = centerRows(state)
    val inner = SPLIT_UNITS - COLUMNS / 2
    fun halves(keys: List<KeySpec>, outer: Float = 0f, center: List<KeySpec> = emptyList()): QwertyRow {
        val (left, right) = keys.take(COLUMNS / 2) to keys.drop(COLUMNS / 2)
        return QwertyRow(gap(outer) + left + gap(inner - outer), center, gap(inner - outer) + right + gap(SPLIT_UNITS - inner + outer - right.width))
    }
    val third = if (symbols) {
        val right = body[2].drop(COLUMNS / 2).map { it.copy(weight = 0.8f) }
        QwertyRow(body[2].take(COLUMNS / 2) + gap(inner), center[2], right + backspace(1.5f))
    } else {
        val (left, right) = body[2].take(4) to body[2].drop(4)
        // 空いた1つ分に「？」を足す
        val question = if (right.size < 4) listOf(state.typed('/')) else emptyList()
        QwertyRow(listOf(state.shiftKey(1.5f)) + left, center[2], right + question + backspace(1.5f))
    }
    val start = listOfNotNull(
        if (state.isDirectInput) null else globe(1.25f),
        if (state.keypad == null) null else keypadKey(1.25f),
        symbolsKey(symbols, 1.25f),
    )
    return listOf(
        halves(DIGITS.map(state::plain)),
        halves(body[0], center = center[0]),
        halves(body[1], inner / 2, center[1]),
        third,
        QwertyRow(start + state.space(SPLIT_UNITS - start.width), center[3], listOf(state.space(2f)) + state.punctuation() + state.enterKey(1.5f)),
    )
}

/** 分けた左右それぞれの幅。文字のキー何個分か */
private const val SPLIT_UNITS = 5.5f

/** 縦か分割の、中の3段。英字に「ー」がなければ、空いている段の右端に足す */
private fun KeyboardUiState.bodyRows(symbols: Boolean, letters: LetterLayout): List<List<KeySpec>> {
    if (symbols) return SYMBOLS.map { it.map(::plain) }
    val rows = letters.onScreen
    val short = if (rows.any { '-' in it }) -1 else listOf(1, 0).firstOrNull { rows[it].length < COLUMNS } ?: -1
    return rows.mapIndexed { i, row ->
        val keys = row.mapIndexed { column, c -> typed(c, HOLDS[i].getOrNull(column)) }
        if (i == short) keys + typed('-') else keys
    }
}

/** 3段目の両端に、シフトと削除を置く */
private fun KeyboardUiState.edited(keys: List<KeySpec>, symbols: Boolean) =
    if (symbols) keys + backspace(1.5f) else listOf(shiftKey(1.5f)) + keys + backspace(1.5f)

/** [c] を打つキー。日本語では、入る字をそのまま書く */
private fun KeyboardUiState.plain(c: Char): KeySpec {
    val shown = if (isJapanese && !isDirectInput) JAPANESE[c] ?: c else c
    return KeySpec("$shown", KeyAction.Character("$c"), description = spoken("$shown"))
}

/** 刻印が [c] のキー。日本語でよく使う「ー」「？」「〜」は、シフトなしで打てるようにする */
private fun KeyboardUiState.typed(c: Char, hold: Char? = null): KeySpec {
    val japanese = isJapanese && !isDirectInput
    val shifted = if (c in 'a'..'z') shift != Shift.OFF else shift != Shift.OFF && !isAutoShift
    val swapped = japanese && c in "/`"
    val typed = when {
        japanese && c == ';' && !shifted -> '-'
        shifted != swapped -> LetterLayout.shifted(c)
        else -> c
    }
    return plain(typed).copy(hold = hold?.toString())
}

private fun KeyboardUiState.punctuation() = listOf(plain(',').copy(hold = "/"), plain('.').copy(hold = "?"))

private fun KeyboardUiState.shiftKey(weight: Float) =
    KeySpec("", KeyAction.Shift, weight, shift.style, description = shift.description, icon = shift.icon)

/** 日本語でも英字でも似た見た目なので、いまの言語をここに出す */
private fun KeyboardUiState.space(weight: Float) = KeySpec(
    when {
        isDirectInput -> "空白"
        isJapanese -> "日本語"
        else -> "English"
    },
    KeyAction.Space,
    weight,
)

private fun KeyboardUiState.enterKey(weight: Float) = KeySpec(
    enterLabel.orEmpty(), KeyAction.Enter, weight, KeyStyle.ACCENT,
    description = enterDescription, icon = KeyIcon.ENTER.takeIf { enterLabel == null },
)

private fun globe(weight: Float) = function("", KeyAction.ToggleLanguage, LANGUAGE_KEY, weight, KeyIcon.GLOBE)
private fun backspace(weight: Float) = function("", KeyAction.Backspace, DELETE_KEY, weight, KeyIcon.BACKSPACE)
private fun keypadKey(weight: Float) = function("123", KeyAction.ShowPane(Pane.NUMBERS), "テンキーに切り替え", weight)
private fun symbolsKey(symbols: Boolean, weight: Float) = KeySpec(if (symbols) "abc" else "記号", null, weight, KeyStyle.FUNCTION, LocalAction.SYMBOLS)

private val List<KeySpec>.width get() = sumOf { it.weight.toDouble() }.toFloat()

private fun String.keys(holds: String = "") =
    mapIndexed { i, c -> KeySpec(c.toString(), KeyAction.Character(c.toString()), hold = holds.getOrNull(i)?.toString()) }

private fun gap(weight: Float) = if (weight > 0.01f) listOf(KeySpec("", null, weight)) else emptyList()

/** 10個に足りない分を、両端のすき間にする */
private fun List<KeySpec>.centered() = gap((COLUMNS - size) / 2f).let { it + this + it }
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
