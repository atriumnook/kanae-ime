package app.kanae.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/**
 * 5列×4段。中央3列が文字、左列が切り替えとカーソル、右列が編集。
 * 日本語・英字・数字で、同じ場所に同じ役割を置く。
 */
@Composable
internal fun FlickKeyboard(state: KeyboardUiState, onKeyAction: (KeyAction) -> Unit, keyHeight: Dp, taps: MultiTap = remember { MultiTap() }) {
    val onAction: (KeyAction) -> Unit = { taps.stop(); onKeyAction(it) }
    val pad = when {
        state.pane != Pane.NUMBERS -> if (state.layout == KeyboardLayout.FLICK_LATIN) FlickPad.LATIN else FlickPad.KANA
        else -> FlickPad.NUMBERS
    }
    Row(Modifier.fillMaxWidth().height(keyHeight * 4)) {
        // 配列が変わったら別のキーとして作り直し、押しかけの指で次の配列の文字を打たせない
        key(pad) {
            Column(Modifier.weight(SIDE_COLUMN)) { LeftKeys(state, pad, onAction) }
            Column(Modifier.weight(TEXT_COLUMNS)) { TextKeys(state, pad, taps, onAction, onKeyAction) }
        }
        Column(Modifier.weight(SIDE_COLUMN)) {
            BackspaceKey(onAction, Modifier.weight(1f))
            SpaceKey(
                {
                    val label = if (state.isConverting) "次候補" else if (state.isComposing) "変換" else "空白"
                    Text(label, color = it, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                },
                onAction,
                state.isConverting,
                Modifier.weight(1f),
                KeyStyle.FUNCTION,
            )
            TapKey(state.enterDescription, KeyStyle.ACCENT, { onAction(KeyAction.Enter) }, Modifier.weight(2f), sound = KeySound.ENTER) {
                state.enterLabel?.let { label -> FunctionLabel(label, it) } ?: KeyIconImage(KeyIcon.ENTER, it)
            }
        }
    }
}

private const val SIDE_COLUMN = 0.85f
private const val TEXT_COLUMNS = 3f
/** 横に並べる数字キーを、かなのキーと同じ幅にするための割合 */
internal const val NUMBERS_SHARE = TEXT_COLUMNS / (TEXT_COLUMNS + SIDE_COLUMN * 2)

/** かなや英字の12キーと並べて出す数字 */
@Composable
internal fun NumberKeys(state: KeyboardUiState, onAction: (KeyAction) -> Unit) = Column {
    numberRows(state).forEach { row ->
        Row(Modifier.weight(1f)) {
            row.forEach { key -> TextKey(key, { onAction(textAction(it, FlickPad.NUMBERS, state)) }, Modifier.weight(1f), latin = false) }
        }
    }
}

private fun numberRows(state: KeyboardUiState) = state.keypad?.let(::keypadKeys) ?: NUMBER_KEYS

private enum class FlickPad { KANA, LATIN, NUMBERS }

@Composable
private fun ColumnScope.LeftKeys(state: KeyboardUiState, pad: FlickPad, onAction: (KeyAction) -> Unit) {
    if (pad == FlickPad.NUMBERS) {
        val label = if (state.isJapanese && !state.isDirectInput) "あ" else "ABC"
        FunctionKey(label, "文字に戻る", Modifier.weight(1f), waits = true) { onAction(KeyAction.ShowPane(Pane.LETTERS)) }
    } else {
        FunctionKey("123", "数字に切り替え", Modifier.weight(1f), waits = true) { onAction(KeyAction.ShowPane(Pane.NUMBERS)) }
    }
    for ((label, direction) in listOf("←" to Direction.LEFT, "→" to Direction.RIGHT)) {
        FunctionKey(label, horizontalArrowDescription(direction, state.isConverting), Modifier.weight(1f), repeats = true) {
            onAction(horizontalArrow(direction, state.isConverting))
        }
    }
    when {
        // 数字の欄には言語も絵文字も要らないので、残りの3つを広げる
        state.isDirectInput -> Unit
        pad == FlickPad.NUMBERS -> FunctionKey(KeyIcon.EMOJI, SYMBOLS_KEY, Modifier.weight(1f)) { onAction(KeyAction.ShowPane(Pane.SYMBOLS)) }
        else -> FunctionKey(KeyIcon.GLOBE, LANGUAGE_KEY, Modifier.weight(1f)) { onAction(KeyAction.ToggleLanguage) }
    }
}

@Composable
private fun ColumnScope.TextKeys(
    state: KeyboardUiState,
    pad: FlickPad,
    taps: MultiTap,
    onAction: (KeyAction) -> Unit,
    /** 続けて押しているかの記録を保ったまま送る */
    onTap: (KeyAction) -> Unit,
) {
    val multiTap = LocalTyping.current.multiTap && pad != FlickPad.NUMBERS
    val upper = pad == FlickPad.LATIN && state.shift != Shift.OFF
    val textKey: @Composable (FlickKey, Modifier) -> Unit = { key, modifier ->
        val shown = if (upper) key.uppercase() else key
        TextKey(shown, { text ->
            val next = if (multiTap && text == shown.center) taps.tap(key) else null
            when {
                next != null -> onTap(KeyAction.Retype(textAction(next, pad, state)))
                multiTap && text == shown.center -> onTap(textAction(text, pad, state))
                else -> onAction(textAction(text, pad, state))
            }
        }, modifier, pad == FlickPad.LATIN)
    }
    val rows = when (pad) {
        FlickPad.KANA -> KANA_KEYS
        FlickPad.LATIN -> LATIN_KEYS
        FlickPad.NUMBERS -> numberRows(state)
    }
    rows.forEach { row -> Row(Modifier.weight(1f)) { row.forEach { textKey(it, Modifier.weight(1f)) } } }
    when (pad) {
        FlickPad.KANA -> Row(Modifier.weight(1f)) {
            FunctionKey("゛゜小", "濁点・半濁点・小文字", Modifier.weight(1f)) { onAction(KeyAction.Modifier) }
            textKey(WA_KEY, Modifier.weight(1f))
            textKey(PUNCTUATION_KEY, Modifier.weight(1f))
        }
        FlickPad.LATIN -> Row(Modifier.weight(1f)) {
            FunctionKey(state.shift.icon, state.shift.description, Modifier.weight(1f), state.shift.style, waits = false) { onAction(KeyAction.Shift) }
            textKey(LATIN_ZERO_KEY, Modifier.weight(1f))
            textKey(LATIN_PUNCTUATION_KEY, Modifier.weight(1f))
        }
        FlickPad.NUMBERS -> Unit
    }
}

/** 数字は「3時」のように続けて変換できるよう読みに入れ、記号はそのまま確定する */
private fun textAction(text: String, pad: FlickPad, state: KeyboardUiState): KeyAction = when {
    pad == FlickPad.KANA -> KeyAction.Kana(text)
    pad == FlickPad.LATIN || state.isDirectInput || !state.isJapanese -> KeyAction.Character(text)
    text.single() in '0'..'9' -> KeyAction.Kana(text)
    else -> KeyAction.Literal(text)
}

@Composable
private fun TextKey(key: FlickKey, onText: (String) -> Unit, modifier: Modifier, latin: Boolean) {
    val guide = LocalTyping.current.flickGuide
    FlickKeyCap(key, onText, modifier) { preview, color ->
        if (preview != null) {
            Text(preview, color = color, fontSize = 28.sp)
        } else if (!guide) {
            val label = key.loneLabel()
            // 全角の句読点は右半分が空いているので、詰めて書く
            val text = buildAnnotatedString {
                append(label)
                if (key == PUNCTUATION_KEY) addStyle(SpanStyle(letterSpacing = (-0.4).em), 0, 2)
            }
            Text(text, color = color, fontSize = if (label.length == 1) 21.sp else 17.sp, maxLines = 1)
        } else {
            Box(Modifier.fillMaxSize().padding(3.dp)) {
                // 英字は g や j が下へはみ出すので、下の数字に重ならないよう小さくして少し上げる
                Text(
                    key.center,
                    Modifier.align(Alignment.Center).offset(y = if (latin) (-1).dp else 0.dp),
                    color = color,
                    fontSize = if (latin) 18.sp else 21.sp,
                )
                Hint(key.left, color, Modifier.align(Alignment.CenterStart).padding(start = 4.dp))
                Hint(key.up, color, Modifier.align(Alignment.TopCenter))
                Hint(key.right, color, Modifier.align(Alignment.CenterEnd).padding(end = 4.dp))
                Hint(key.down, color, Modifier.align(Alignment.BottomCenter))
            }
        }
    }
}

@Composable
internal fun Hint(text: String?, color: Color, modifier: Modifier = Modifier) {
    if (text == null) return
    // 9sp の細い線は読みにくいので、中央の字より太くする
    Text(text, modifier, color.copy(alpha = 0.6f), fontSize = 9.sp, fontWeight = FontWeight.Medium, lineHeight = 10.sp)
}

@Composable
private fun FunctionKey(
    label: String,
    description: String,
    modifier: Modifier,
    repeats: Boolean = false,
    waits: Boolean = false,
    onTap: () -> Unit,
) {
    TapKey(description, KeyStyle.FUNCTION, onTap, modifier, repeats, waits) { FunctionLabel(label, it) }
}

@Composable
private fun FunctionLabel(label: String, color: Color) =
    Text(label, color = color, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1)

@Composable
private fun FunctionKey(
    icon: KeyIcon,
    description: String,
    modifier: Modifier,
    style: KeyStyle = KeyStyle.FUNCTION,
    waits: Boolean = true,
    onTap: () -> Unit,
) {
    TapKey(description, style, onTap, modifier, waits = waits) { KeyIconImage(icon, it) }
}
