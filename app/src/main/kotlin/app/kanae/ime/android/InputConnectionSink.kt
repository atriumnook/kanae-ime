package app.kanae.ime.android

import android.inputmethodservice.InputMethodService
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.UnderlineSpan
import android.view.KeyEvent
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import app.kanae.ime.CursorSteps
import app.kanae.ime.TextSink
import app.kanae.ui.Direction

internal class InputConnectionSink(private val service: InputMethodService) : TextSink {
    // 欄が替わるたびに別物になるので、持ち続けずに毎回取り直す
    private val connection get() = service.currentInputConnection

    private val steps = CursorSteps(HandlerDelay(), ::press)
    /** カーソルを動かしている間に [finishComposing] を頼まれた。1つ送るたびに行う */
    private var finishesEachStep = false

    fun onCursorMoved() = steps.onMoved()

    fun onNewField() {
        steps.reset()
        finishesEachStep = false
    }

    /** 動かしている途中のカーソルを、先に動かし終える */
    private fun finishMoving() {
        if (steps.isIdle) return
        steps.finish()
        if (finishesEachStep) connection?.finishComposingText()
    }

    override fun commit(text: String) {
        finishMoving()
        connection?.commitText(text, 1)
    }

    override fun setComposing(text: String, focus: IntRange?, caret: Int?) {
        finishMoving()
        val c = connection ?: return
        c.setComposingText(if (focus == null) text else highlight(text, focus), 1)
        // setComposingText では、カーソルを文字の途中に置けない。末尾に置かれたので、そこから戻る
        if (caret != null) endOfSelection(c)?.let { end -> (end - text.length + caret).let { c.setSelection(it, it) } }
    }

    /** 欄の先頭から数えたカーソルの位置。わからなければ null */
    private fun endOfSelection(c: InputConnection): Int? =
        c.getExtractedText(ExtractedTextRequest().apply { hintMaxChars = 1 }, 0)?.let { (it.startOffset + it.selectionEnd).takeIf { end -> end >= 0 } }

    override fun finishComposing() {
        // 動かしたカーソルが反映される前に行うと、元の位置に戻ることがある
        if (steps.isIdle) connection?.finishComposingText() else finishesEachStep = true
    }

    /** 選んでいる文節に背景をつける。下線は、何も指定しない場合と同じものを自分で引く */
    private fun highlight(text: String, focus: IntRange) = SpannableString(text).apply {
        setSpan(UnderlineSpan(), 0, length, COMPOSING)
        setSpan(BackgroundColorSpan(FOCUS_COLOR), focus.first, focus.last + 1, COMPOSING)
    }

    override fun endsWith(text: String) = connection?.getTextBeforeCursor(text.length, 0)?.toString() == text

    /** キーイベントなら、範囲選択や絵文字の削除を入力先のアプリに任せられる */
    override fun deleteBackward() {
        finishMoving()
        service.sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
    }

    override fun textBefore(max: Int): String? {
        val c = connection ?: return null
        if (!c.getSelectedText(0).isNullOrEmpty()) return null
        return c.getTextBeforeCursor(max, 0)?.toString()
    }

    override fun charAfter() = connection?.getTextAfterCursor(1, 0)?.firstOrNull()

    override fun selectedText() = connection?.getSelectedText(0)?.toString().orEmpty()

    override fun deleteBefore(length: Int) {
        finishMoving()
        connection?.deleteSurroundingText(length, 0)
    }

    override fun wantsCapital(): Boolean {
        val type = service.currentInputEditorInfo?.inputType ?: return false
        return type and CAPS != 0 && (connection?.getCursorCapsMode(type) ?: 0) != 0
    }

    override fun moveCursor(direction: Direction, staysInField: Boolean) = steps.move(direction, staysInField)

    private fun press(direction: Direction, staysInField: Boolean): Boolean {
        if (finishesEachStep) connection?.finishComposingText()
        if (staysInField && isAtEnd(direction)) return false
        service.sendDownUpKeyEvents(
            when (direction) {
                Direction.LEFT -> KeyEvent.KEYCODE_DPAD_LEFT
                Direction.UP -> KeyEvent.KEYCODE_DPAD_UP
                Direction.RIGHT -> KeyEvent.KEYCODE_DPAD_RIGHT
                Direction.DOWN -> KeyEvent.KEYCODE_DPAD_DOWN
            },
        )
        return true
    }

    /** 端で矢印キーを送ると、入力先の選択がほかの欄やボタンへ移り、キーボードが閉じることがある。わからない欄では false */
    private fun isAtEnd(direction: Direction): Boolean {
        val isVertical = direction == Direction.UP || direction == Direction.DOWN
        val type = service.currentInputEditorInfo?.inputType ?: 0
        val isText = type and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_TEXT
        if (isVertical && isText && type and (InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_IME_MULTI_LINE) == 0) return true
        val rest = if (direction == Direction.LEFT || direction == Direction.UP) connection?.getTextBeforeCursor(1, 0) else connection?.getTextAfterCursor(1, 0)
        return rest != null && rest.isEmpty()
    }

    override fun pressTab() {
        finishMoving()
        service.sendDownUpKeyEvents(KeyEvent.KEYCODE_TAB)
    }

    override fun performEnter() {
        finishMoving()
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

    private companion object {
        const val CAPS = InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_FLAG_CAP_WORDS or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        const val COMPOSING = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE or Spanned.SPAN_COMPOSING
        /** 明るい画面でも暗い画面でも字が読める、半透明の紫 */
        const val FOCUS_COLOR = 0x597F67BE
    }
}
