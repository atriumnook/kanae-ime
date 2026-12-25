package app.kanae.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** コピーした文と定型文の一覧。選ぶとそのまま入る。 */
@Composable
internal fun ClipPanel(state: KeyboardUiState, onAction: (KeyAction) -> Unit, height: Dp) {
    Column(Modifier.fillMaxWidth().height(height)) {
        ClipList(state, onAction, Modifier.weight(1f).fillMaxWidth())
        PanelKeys(state, onAction) {
            BarButton(KeyIcon.ADD_WORD, "単語と定型文を編集") { onAction(KeyAction.OpenDictionary) }
        }
    }
}

@Composable
internal fun ClipList(state: KeyboardUiState, onAction: (KeyAction) -> Unit, modifier: Modifier) = LazyColumn(modifier) {
    item { Heading("コピーした文") }
    if (state.clips.isEmpty()) item { Note("ここには、コピーした文が1時間だけ残ります。") }
    items(state.clips) { text ->
        TextRow(text, onAction) {
            BarButton(KeyIcon.PIN, "定型文にする") { onAction(KeyAction.KeepClip(text)) }
            BarButton(KeyIcon.CLOSE, "履歴から消す") { onAction(KeyAction.ForgetClip(text)) }
        }
    }
    item { Heading("定型文") }
    if (state.phrases.isEmpty()) item { Note("よく使う文を登録しておくと、ここから入れられます。") }
    items(state.phrases) { TextRow(it, onAction) {} }
}

@Composable
private fun TextRow(text: String, onAction: (KeyAction) -> Unit, buttons: @Composable () -> Unit) {
    val feedback = LocalKeyFeedback.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .weight(1f)
                .clip(RoundedCornerShape(10.dp))
                .clickable { feedback.press(KeySound.STANDARD); onAction(KeyAction.Literal(text)) }
                .heightIn(min = 44.dp)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(text.trim(), color = MaterialTheme.colorScheme.onSurface, fontSize = 15.sp, lineHeight = 20.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        buttons()
    }
}

@Composable
private fun Heading(text: String) = Text(
    text, Modifier.padding(start = 12.dp, top = 6.dp, bottom = 2.dp),
    color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, fontWeight = FontWeight.Medium,
)

@Composable
private fun Note(text: String) = Text(
    text, Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
    color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp, lineHeight = 18.sp,
)
