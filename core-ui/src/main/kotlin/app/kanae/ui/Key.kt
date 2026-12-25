package app.kanae.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.dp

private const val REPEAT_DELAY_MS = 400L
private const val REPEAT_INTERVAL_MS = 50L
internal val FLICK_THRESHOLD = 16.dp
internal val CURSOR_STEP = 14.dp

/** 触れる範囲はマス全体、見た目はその内側。キーのすき間を押しても反応する。 */
@Composable
internal fun KeyCap(
    description: String,
    style: KeyStyle,
    pressed: Boolean,
    onClick: () -> Unit,
    gesture: Modifier,
    modifier: Modifier = Modifier,
    content: @Composable (contentColor: Color) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val (background, foreground) = when {
        pressed -> colors.primary to colors.onPrimary
        style == KeyStyle.CHARACTER -> colors.surface to colors.onSurface
        style == KeyStyle.FUNCTION -> colors.secondaryContainer to colors.onSecondaryContainer
        else -> colors.primaryContainer to colors.onPrimaryContainer
    }
    Box(
        modifier
            .fillMaxSize()
            .then(gesture)
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
                onClick { onClick(); true }
            }
            .padding(2.5.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(background),
        contentAlignment = Alignment.Center,
    ) { content(foreground) }
}

/** 離したときに [onTap]。[repeats] なら押し続ける間くり返す。 */
@Composable
internal fun TapKey(
    description: String,
    style: KeyStyle,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
    repeats: Boolean = false,
    content: @Composable (contentColor: Color) -> Unit,
) {
    var pressed by remember { mutableStateOf(false) }
    val currentOnTap by rememberUpdatedState(onTap)
    val gesture = Modifier.pointerInput(repeats) {
        awaitEachGesture {
            val down = awaitFirstDown().also { it.consume() }
            pressed = true
            try {
                if (repeats) {
                    currentOnTap()
                    var wait = REPEAT_DELAY_MS
                    while (withTimeoutOrNull(wait) { trackUntilUp(down) {} } == null) {
                        currentOnTap()
                        wait = REPEAT_INTERVAL_MS
                    }
                } else if (trackUntilUp(down) {} != null) {
                    currentOnTap()
                }
            } finally {
                pressed = false
            }
        }
    }
    KeyCap(description, style, pressed, onTap, gesture, modifier, content)
}

@Composable
internal fun FlickKeyCap(
    key: FlickKey,
    onText: (String) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (preview: String?, contentColor: Color) -> Unit,
) {
    var preview by remember { mutableStateOf<String?>(null) }
    val currentOnText by rememberUpdatedState(onText)
    // シフトで文字が変わっても、押している途中の指を落とさない
    val currentKey by rememberUpdatedState(key)
    val gesture = Modifier.pointerInput(Unit) {
        val threshold = FLICK_THRESHOLD.toPx()
        awaitEachGesture {
            val down = awaitFirstDown().also { it.consume() }
            fun textAt(offset: Offset) = currentKey.resolve(flickDirection(offset.x, offset.y, threshold))
            preview = currentKey.center
            try {
                trackUntilUp(down) { preview = textAt(it) }?.let { currentOnText(textAt(it)) }
            } finally {
                preview = null
            }
        }
    }
    KeyCap(key.center, KeyStyle.CHARACTER, preview != null, { onText(key.center) }, gesture, modifier) {
        content(preview, it)
    }
}

/** タップで空白・変換、左右スワイプでカーソル移動。変換中のスワイプは、選ぶ文節を隣へ移す。 */
@Composable
internal fun SpaceKey(
    label: @Composable (Color) -> Unit,
    onAction: (KeyAction) -> Unit,
    isConverting: Boolean,
    modifier: Modifier = Modifier,
    style: KeyStyle = KeyStyle.CHARACTER,
) {
    var pressed by remember { mutableStateOf(false) }
    val currentOnAction by rememberUpdatedState(onAction)
    val currentIsConverting by rememberUpdatedState(isConverting)
    val gesture = Modifier.pointerInput(Unit) {
        val step = CURSOR_STEP.toPx()
        awaitEachGesture {
            val down = awaitFirstDown().also { it.consume() }
            val converting = currentIsConverting
            val swipe = SpaceSwipe(if (converting) step * 2 else step)
            fun move(offset: Offset) {
                val delta = swipe.update(offset.x)
                val action = when {
                    converting -> KeyAction.FocusSegment(forward = delta > 0)
                    else -> KeyAction.MoveCursor(if (delta < 0) Direction.LEFT else Direction.RIGHT)
                }
                repeat(kotlin.math.abs(delta)) { currentOnAction(action) }
            }
            pressed = true
            try {
                val end = trackUntilUp(down, ::move)
                if (end != null) {
                    move(end)
                    if (!swipe.hasMoved) currentOnAction(KeyAction.Space)
                }
            } finally {
                pressed = false
            }
        }
    }
    KeyCap("空白", style, pressed, { onAction(KeyAction.Space) }, gesture, modifier, label)
}

/** 指が離れるまで追い、押した位置からの移動量を返す。横取りされたら null。 */
private suspend fun AwaitPointerEventScope.trackUntilUp(
    down: PointerInputChange,
    onMove: (Offset) -> Unit,
): Offset? {
    while (true) {
        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: return null
        val offset = change.position - down.position
        if (change.changedToUp()) {
            change.consume()
            return offset
        }
        if (change.isConsumed) return null
        change.consume()
        onMove(offset)
    }
}
