package app.kanae.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 5列×4段。中央3列が文字、左列が切り替えとカーソル、右列が編集。
 * 日本語と英字で同じ場所に同じ役割を置く。
 */
@Composable
internal fun FlickKeyboard(state: KeyboardUiState, onAction: (KeyAction) -> Unit, keyHeight: Dp) {
    val latin = state.layout == KeyboardLayout.FLICK_LATIN
    var shift by remember(latin) { mutableStateOf(false) }
    val onText: (String) -> Unit = {
        onAction(if (latin) KeyAction.Character(it) else KeyAction.Kana(it))
        shift = false
    }
    val textKey: @Composable (FlickKey, Modifier) -> Unit = { key, modifier ->
        TextKey(if (shift) key.uppercase() else key, onText, modifier, latin)
    }
    Row(Modifier.fillMaxWidth().height(keyHeight * 4)) {
        Column(Modifier.weight(0.85f)) {
            FunctionKey(KeyIcon.QWERTY, "QWERTYに切り替え", Modifier.weight(1f)) { onAction(KeyAction.ToggleQwerty) }
            for ((label, direction) in listOf("←" to Direction.LEFT, "→" to Direction.RIGHT)) {
                val description = horizontalArrowDescription(direction, state.isConverting)
                FunctionKey(label, description, Modifier.weight(1f), repeats = true) {
                    onAction(horizontalArrow(direction, state.isConverting))
                }
            }
            FunctionKey(KeyIcon.GLOBE, LANGUAGE_KEY, Modifier.weight(1f)) { onAction(KeyAction.ToggleLanguage) }
        }
        // 言語が変わったら別のキーとして作り直し、押しかけの指で次の言語の文字を打たせない
        key(latin) {
            Column(Modifier.weight(3f)) {
                (if (latin) LATIN_KEYS else KANA_KEYS).forEach { row ->
                    Row(Modifier.weight(1f)) { row.forEach { textKey(it, Modifier.weight(1f)) } }
                }
                Row(Modifier.weight(1f)) {
                    if (latin) {
                        val style = if (shift) KeyStyle.ACCENT else KeyStyle.FUNCTION
                        FunctionKey(KeyIcon.SHIFT, "シフト", Modifier.weight(1f), style) { shift = !shift }
                    } else {
                        FunctionKey("゛゜小", "濁点・半濁点・小文字", Modifier.weight(1f)) { onAction(KeyAction.Modifier) }
                    }
                    textKey(if (latin) LATIN_ZERO_KEY else WA_KEY, Modifier.weight(1f))
                    textKey(if (latin) LATIN_PUNCTUATION_KEY else PUNCTUATION_KEY, Modifier.weight(1f))
                }
            }
        }
        Column(Modifier.weight(0.85f)) {
            FunctionKey(KeyIcon.BACKSPACE, "削除", Modifier.weight(1f), repeats = true) { onAction(KeyAction.Backspace) }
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
            TapKey(ENTER_KEY, KeyStyle.ACCENT, { onAction(KeyAction.Enter) }, Modifier.weight(2f)) {
                if (state.isComposing) FunctionLabel("確定", it) else KeyIconImage(KeyIcon.ENTER, it)
            }
        }
    }
}

@Composable
private fun TextKey(key: FlickKey, onText: (String) -> Unit, modifier: Modifier, latin: Boolean) {
    FlickKeyCap(key, onText, modifier) { preview, color ->
        if (preview != null) {
            Text(preview, color = color, fontSize = 28.sp)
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
private fun Hint(text: String?, color: Color, modifier: Modifier) {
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
    onTap: () -> Unit,
) {
    TapKey(description, KeyStyle.FUNCTION, onTap, modifier, repeats) { FunctionLabel(label, it) }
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
    repeats: Boolean = false,
    onTap: () -> Unit,
) {
    TapKey(description, style, onTap, modifier, repeats) { KeyIconImage(icon, it) }
}
