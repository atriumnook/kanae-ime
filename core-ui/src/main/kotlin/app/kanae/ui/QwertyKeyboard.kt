package app.kanae.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 分割した片側の幅。親指が届く約61mm。画面が狭ければ、中央のキーが入る分を残す */
private val SPLIT_SIDE = 292.dp
private const val SPLIT_SIDE_MAX = 0.33f
/** 中央のキーの、画面の幅に対する割合 */
private const val CENTER_KEY = 0.068f

@Composable
internal fun QwertyKeyboard(state: KeyboardUiState, onAction: (KeyAction) -> Unit, keyHeight: Dp) {
    var symbols by remember(state.layout, state.isJapanese) { mutableStateOf(false) }

    val onKey: (KeySpec) -> Unit = { spec ->
        when (spec.local) {
            LocalAction.SYMBOLS -> symbols = !symbols
            null -> spec.action?.let(onAction)
        }
    }

    val rows = qwertyRows(state, symbols, LocalTyping.current.letters)
    if (state.layout != KeyboardLayout.SPLIT_QWERTY) return KeyRows(rows, { it.left }, state, onKey, onAction, keyHeight, Modifier.fillMaxWidth())
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val side = Modifier.width(minOf(SPLIT_SIDE, maxWidth * SPLIT_SIDE_MAX))
        val centerKey = maxWidth * CENTER_KEY
        Row(Modifier.fillMaxWidth()) {
            KeyRows(rows, { it.left }, state, onKey, onAction, keyHeight, side)
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.height(keyHeight), verticalAlignment = Alignment.CenterVertically) { CenterChoice(state, onAction) }
                if (state.shownCenter == SplitCenter.CLIPS) {
                    ClipList(state, onAction, Modifier.fillMaxWidth().height(keyHeight * 4))
                } else {
                    rows.drop(1).forEach { row ->
                        Row(Modifier.width(centerKey * maxOf(1, row.center.size)).height(keyHeight)) { Keys(row.center, state, onKey, onAction) }
                    }
                }
            }
            KeyRows(rows, { it.right }, state, onKey, onAction, keyHeight, side)
        }
    }
}

/** 分割した中央に何を置くかを選ぶ */
@Composable
private fun CenterChoice(state: KeyboardUiState, onAction: (KeyAction) -> Unit) {
    @Composable
    fun choice(icon: KeyIcon, description: String, center: SplitCenter) =
        BarButton(icon, description, isOn = state.shownCenter == center) { onAction(KeyAction.SetCenter(center)) }
    choice(KeyIcon.ARROWS, "中央に矢印", SplitCenter.ARROWS)
    choice(KeyIcon.TWELVE_KEYS, "中央に数字", SplitCenter.NUMBERS)
    if (!state.isDirectInput) choice(KeyIcon.CLIP, "中央にクリップボードと定型文", SplitCenter.CLIPS)
}

@Composable
private fun KeyRows(
    rows: List<QwertyRow>,
    side: (QwertyRow) -> List<KeySpec>,
    state: KeyboardUiState,
    onKey: (KeySpec) -> Unit,
    onAction: (KeyAction) -> Unit,
    keyHeight: Dp,
    modifier: Modifier,
) = Column(modifier) {
    rows.forEach { row -> Row(Modifier.fillMaxWidth().height(keyHeight * row.height)) { Keys(side(row), state, onKey, onAction) } }
}

@Composable
private fun RowScope.Keys(keys: List<KeySpec>, state: KeyboardUiState, onKey: (KeySpec) -> Unit, onAction: (KeyAction) -> Unit) {
    val holds = LocalTyping.current.holdSymbols
    keys.forEachIndexed { index, spec ->
        val hold = spec.hold.takeIf { holds }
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
                    onHold = hold?.let { { onAction(KeyAction.Character(it)) } },
                    holdName = hold,
                ) {
                    val small = spec.label.length > 1
                    if (spec.icon != null) KeyIconImage(spec.icon, it) else Text(
                        spec.label,
                        color = it,
                        fontSize = if (small) 13.sp else 19.sp,
                        fontWeight = if (small) FontWeight.Medium else null,
                        maxLines = 1,
                    )
                    hold?.let { text -> Box(Modifier.fillMaxSize().padding(end = 3.dp, top = 1.dp), Alignment.TopEnd) { Hint(text, it) } }
                }
            }
        }
    }
}

private val KeyAction?.changesLayout
    get() = this is KeyAction.ShowPane || this == KeyAction.ToggleLanguage || this == KeyAction.ToggleQwerty || this == KeyAction.ToggleSplit
