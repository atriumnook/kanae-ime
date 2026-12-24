package app.kanae.ime.android

import android.inputmethodservice.InputMethodService
import android.view.KeyEvent
import app.kanae.ime.TextSink
import app.kanae.ui.Direction

internal class InputConnectionSink(private val service: InputMethodService) : TextSink {
    // 欄が替わるたびに別物になるので、持ち続けずに毎回取り直す
    private val connection get() = service.currentInputConnection

    override fun commit(text: String) {
        connection?.commitText(text, 1)
    }

    override fun setComposing(text: String) {
        connection?.setComposingText(text, 1)
    }

    /** キーイベントなら、範囲選択や絵文字の削除を入力先のアプリに任せられる */
    override fun deleteBackward() = service.sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)

    override fun moveCursor(direction: Direction) = service.sendDownUpKeyEvents(
        when (direction) {
            Direction.LEFT -> KeyEvent.KEYCODE_DPAD_LEFT
            Direction.UP -> KeyEvent.KEYCODE_DPAD_UP
            Direction.RIGHT -> KeyEvent.KEYCODE_DPAD_RIGHT
            Direction.DOWN -> KeyEvent.KEYCODE_DPAD_DOWN
        },
    )

    override fun performEnter() {
        if (!service.sendDefaultEditorAction(true)) service.sendKeyChar('\n')
    }

    override fun batch(block: () -> Unit) {
        val c = connection
        c?.beginBatchEdit()
        try {
            block()
        } finally {
            c?.endBatchEdit()
        }
    }
}
