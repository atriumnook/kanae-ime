package app.kanae.ui

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * 離した順ではなく、押した順に文字を入れる。
 * 速く打つと、前のキーを離すより先に次のキーに触れる。そのときは、前のキーを離したことにする。
 */
class PressOrder {
    private val held = mutableListOf<Press>()

    /** [waits] なら、次のキーに触れても離すまで待つ。配列を変えるキーが、押しかけの指の下のキーを入れ替えないように */
    fun press(waits: Boolean = false, enter: () -> Unit): Press {
        held.filterNot { it.waits }.forEach { it.settle() }
        return Press(waits, enter).also { held += it }
    }

    inner class Press internal constructor(internal val waits: Boolean, private val enter: () -> Unit) {
        /** false なら、もう入れたか取り消した。指が残っていても何もしない */
        var isOpen = true
            private set

        fun settle() {
            if (!isOpen) return
            cancel()
            enter()
        }

        fun cancel() {
            isOpen = false
            held -= this
        }
    }
}

internal val LocalPressOrder = staticCompositionLocalOf { PressOrder() }
