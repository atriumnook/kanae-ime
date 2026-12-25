package app.kanae.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp

private const val SPLIT_GAP = 0.34f

@Composable
internal fun QwertyKeyboard(state: KeyboardUiState, onAction: (KeyAction) -> Unit, keyHeight: Dp) {
    var symbols by remember(state.layout, state.isJapanese) { mutableStateOf(false) }

    val onKey: (KeySpec) -> Unit = { spec ->
        when (spec.local) {
            LocalAction.SYMBOLS -> symbols = !symbols
            null -> spec.action?.let(onAction)
        }
    }

    Column(Modifier.fillMaxWidth()) {
        qwertyRows(state, symbols).forEach { row ->
            Row(Modifier.fillMaxWidth().height(keyHeight)) {
                if (row.right.isEmpty()) {
                    Keys(row.left, state, onKey, onAction)
                } else {
                    Row(Modifier.weight((1 - SPLIT_GAP) / 2)) { Keys(row.left, state, onKey, onAction) }
                    CenterKeys(row.center, state, onKey, onAction)
                    Row(Modifier.weight((1 - SPLIT_GAP) / 2)) { Keys(row.right, state, onKey, onAction) }
                }
            }
        }
    }
}

/** 分割した中央。矢印キーを通常のキー幅でまん中に寄せる。 */
@Composable
private fun RowScope.CenterKeys(keys: List<KeySpec>, state: KeyboardUiState, onKey: (KeySpec) -> Unit, onAction: (KeyAction) -> Unit) {
    Row(Modifier.weight(SPLIT_GAP)) {
        val side = (5f - keys.size) / 2
        Spacer(Modifier.weight(side))
        Keys(keys, state, onKey, onAction)
        Spacer(Modifier.weight(side))
    }
}

@Composable
private fun RowScope.Keys(keys: List<KeySpec>, state: KeyboardUiState, onKey: (KeySpec) -> Unit, onAction: (KeyAction) -> Unit) {
    keys.forEachIndexed { index, spec ->
        val modifier = Modifier.weight(spec.weight)
        // Shift で文字が変わっても同じキーとして扱い、押している途中の指を落とさない
        key(index) {
            when {
                spec.action == null && spec.local == null -> Spacer(modifier)
                spec.action == KeyAction.Space -> SpaceKey(
                    { Text(spec.label, color = it, fontSize = 14.sp, fontWeight = FontWeight.Medium) },
                    onAction,
                    state.isConverting,
                    modifier,
                )
                spec.action == KeyAction.Backspace -> BackspaceKey(onAction, modifier)
                else -> TapKey(
                    spec.description,
                    spec.style,
                    { onKey(spec) },
                    modifier,
                    repeats = spec.action is KeyAction.MoveCursor || spec.action is KeyAction.ResizeSegment,
                    waits = spec.local != null || spec.action.changesLayout,
                    sound = if (spec.action == KeyAction.Enter) KeySound.ENTER else KeySound.STANDARD,
                ) {
                    val small = spec.label.length > 1
                    if (spec.icon != null) KeyIconImage(spec.icon, it) else Text(
                        spec.label,
                        color = it,
                        fontSize = if (small) 13.sp else 19.sp,
                        fontWeight = if (small) FontWeight.Medium else null,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

private val KeyAction?.changesLayout
    get() = this is KeyAction.ShowPane || this == KeyAction.ToggleLanguage || this == KeyAction.ToggleQwerty || this == KeyAction.ToggleSplit
