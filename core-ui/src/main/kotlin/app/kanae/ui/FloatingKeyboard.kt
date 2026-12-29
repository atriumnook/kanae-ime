package app.kanae.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

/** 浮かせたキーボードの場所。動かせる幅と高さに対する割合なので、画面の向きが変わってもはみ出さない。 */
data class FloatPlace(val x: Float = 1f, val y: Float = 1f)

const val FLOATING_WIDTH_DP = 380

/** 与えられた広さのどこかに [content] を浮かせ、下のつまみで動かせるようにする。[onBounds] には占めている範囲を渡す。 */
@Composable
fun FloatingKeyboard(
    place: FloatPlace,
    onMoved: (FloatPlace) -> Unit,
    onBounds: (Rect) -> Unit,
    modifier: Modifier = Modifier,
    opacity: Float = 1f,
    content: @Composable () -> Unit,
) {
    var area by remember { mutableStateOf(IntSize.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var now by remember(place) { mutableStateOf(place) }
    val moved by rememberUpdatedState(onMoved)
    Box(modifier.fillMaxSize().onSizeChanged { area = it }, contentAlignment = BiasAlignment(now.x * 2 - 1, now.y * 2 - 1)) {
        Column(
            Modifier
                .width(FLOATING_WIDTH_DP.dp)
                .onGloballyPositioned { size = it.size; onBounds(it.boundsInRoot()) }
                .alpha(opacity)
                .shadow(6.dp, SHAPE)
                .clip(SHAPE)
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            content()
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(28.dp)
                    .semantics {
                        contentDescription = "動かすつまみ"
                        customActions = listOf("左へ" to Offset(-0.5f, 0f), "右へ" to Offset(0.5f, 0f), "上へ" to Offset(0f, -0.5f), "下へ" to Offset(0f, 0.5f))
                            .map { (name, by) ->
                                CustomAccessibilityAction(name) {
                                    now = FloatPlace((now.x + by.x).coerceIn(0f, 1f), (now.y + by.y).coerceIn(0f, 1f))
                                    moved(now)
                                    true
                                }
                            }
                    }
                    .pointerInput(Unit) {
                        detectDragGestures(onDragEnd = { moved(now) }, onDragCancel = { moved(now) }) { change, by ->
                            change.consume()
                            now = FloatPlace(shift(now.x, by.x, area.width - size.width), shift(now.y, by.y, area.height - size.height))
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(width = 56.dp, height = 4.dp).clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.onSurfaceVariant))
            }
        }
    }
}

private fun shift(now: Float, by: Float, room: Int) = if (room <= 0) now else (now + by / room).coerceIn(0f, 1f)

private val SHAPE = RoundedCornerShape(16.dp)
