package app.kanae.ime

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput

/** キーより先にタッチを見て、起きた時刻を覚える。長押しのくり返しのように、タッチと関係なく動くときは残さない */
class TouchClock {
    /** いま配っているタッチが起きた時刻。配り終えたら null */
    var touchedAt: Long? = null
        private set

    val modifier = Modifier.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                touchedAt = awaitPointerEvent(PointerEventPass.Initial).changes.maxOfOrNull { it.uptimeMillis }
                awaitPointerEvent(PointerEventPass.Final)
                touchedAt = null
            }
        }
    }
}
