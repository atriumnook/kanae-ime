package app.kanae.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min

/** タブレットの12キーの寸法。1dp は Tab S9+ で約0.21mm */
internal class PadSize(
    /** かなのキーの間隔 */
    val key: Dp,
    /** 両端の列の幅の、[key] に対する割合 */
    val side: Float,
    /** 数字キーの間隔 */
    val number: Dp,
    /** 左右に空ける幅 */
    val margin: Dp,
    /** 隣のキーとのすき間の半分 */
    val gap: Dp,
)

/**
 * 机に置いて打つときは、画面の幅に合わせて広げる。
 * 両手で持って打つときは、親指が「あ」の列まで届く幅にし、握った手が触れる左右約12mmにはキーを置かない。
 */
internal fun padSize(width: Dp, held: Boolean): PadSize = if (held) {
    val key = min(64.dp, (width - HOLD_MARGIN * 2 - SAFE_GAP * 3) / (3 + 3 + HOLD_SIDE * 2))
    PadSize(key, HOLD_SIDE, key, HOLD_MARGIN, 3.dp)
} else {
    val unit = width / 1280
    PadSize(unit * 106.5f, 1f, unit * 133.7f, unit * 151, (unit * 6.3f).coerceAtLeast(2.5.dp))
}

internal val HOLD_MARGIN = 57.dp
private const val HOLD_SIDE = 0.95f
/** かなと「消す・変換・確定」の間に足す、押しても何も起きないすき間 */
private val SAFE_GAP = 8.dp

/** キーの1段の高さ。机では約14mm、持つときは約12.5mm */
internal fun padRow(held: Boolean): Dp = if (held) 60.dp else 68.4.dp

/** タブレットの12キー。右にかな、左に数字を並べる */
@Composable
internal fun TabletPad(state: KeyboardUiState, onAction: (KeyAction) -> Unit, keyHeight: Dp) {
    val taps = remember { MultiTap() }
    val held = LocalTyping.current.tabletHold
    BoxWithConstraints(Modifier.fillMaxWidth().height(keyHeight * 4)) {
        val size = padSize(maxWidth, held)
        CompositionLocalProvider(LocalKeyGap provides size.gap) {
            // 数字の画面を開いている間は、同じ数字が2つ並ぶだけになる
            if (state.pane != Pane.NUMBERS) Box(Modifier.padding(start = size.margin).width(size.number * 3).fillMaxHeight()) {
                NumberKeys(state) { taps.stop(); onAction(it) }
            }
            Box(Modifier.align(Alignment.CenterEnd).padding(end = size.margin).width(size.key * (3 + size.side * 2) + SAFE_GAP).fillMaxHeight()) {
                FlickKeyboard(state, onAction, keyHeight, taps, size.side, SAFE_GAP)
            }
        }
    }
}
