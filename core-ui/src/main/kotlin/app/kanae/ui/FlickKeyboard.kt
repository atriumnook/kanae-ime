package app.kanae.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 5列×4段。中央3列がかな、左列が切り替えとカーソル、右列が編集。 */
@Composable
internal fun FlickKeyboard(state: KeyboardUiState, onAction: (KeyAction) -> Unit, keyHeight: Dp) {
    val onKana: (String) -> Unit = { onAction(KeyAction.Kana(it)) }
    Row(Modifier.fillMaxWidth().height(keyHeight * 4)) {
        Column(Modifier.weight(0.85f)) {
            FunctionKey("🌐", "キーボードの切り替え", Modifier.weight(1f)) { onAction(KeyAction.SwitchInputMethod) }
            FunctionKey("←", "カーソルを左へ", Modifier.weight(1f), repeats = true) { onAction(KeyAction.MoveCursor(Direction.LEFT)) }
            FunctionKey("→", "カーソルを右へ", Modifier.weight(1f), repeats = true) { onAction(KeyAction.MoveCursor(Direction.RIGHT)) }
            FunctionKey("ABC", "英字に切り替え", Modifier.weight(1f)) { onAction(KeyAction.ToggleLanguage) }
        }
        Column(Modifier.weight(3f)) {
            KANA_KEYS.forEach { row ->
                Row(Modifier.weight(1f)) { row.forEach { KanaKey(it, onKana, Modifier.weight(1f)) } }
            }
            Row(Modifier.weight(1f)) {
                FunctionKey("゛゜小", "濁点・半濁点・小文字", Modifier.weight(1f)) { onAction(KeyAction.Modifier) }
                KanaKey(WA_KEY, onKana, Modifier.weight(1f))
                KanaKey(PUNCTUATION_KEY, onKana, Modifier.weight(1f))
            }
        }
        Column(Modifier.weight(0.85f)) {
            FunctionKey("⌫", "削除", Modifier.weight(1f), repeats = true) { onAction(KeyAction.Backspace) }
            SpaceKey(
                { Text(if (state.isComposing) "変換" else "空白", color = it, fontSize = 14.sp, fontWeight = FontWeight.Medium) },
                onAction,
                Modifier.weight(1f),
                KeyStyle.FUNCTION,
            )
            FunctionKey(
                if (state.isComposing) "確定" else "⏎",
                "改行・確定",
                Modifier.weight(2f),
                KeyStyle.ACCENT,
            ) { onAction(KeyAction.Enter) }
        }
    }
}

@Composable
private fun KanaKey(key: FlickKey, onText: (String) -> Unit, modifier: Modifier) {
    FlickKeyCap(key, onText, modifier) { preview, color ->
        if (preview != null) {
            Text(preview, color = color, fontSize = 28.sp)
        } else {
            Box(Modifier.fillMaxSize().padding(3.dp)) {
                Text(key.center, Modifier.align(Alignment.Center), color = color, fontSize = 21.sp)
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
    style: KeyStyle = KeyStyle.FUNCTION,
    repeats: Boolean = false,
    onTap: () -> Unit,
) {
    TapKey(description, style, onTap, modifier, repeats) {
        Text(label, color = it, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}
