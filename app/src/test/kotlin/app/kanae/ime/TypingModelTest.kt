package app.kanae.ime

import app.kanae.bridge.LiveSettings
import app.kanae.bridge.RustInputEngine
import app.kanae.ui.Direction
import app.kanae.ui.KeyAction
import app.kanae.ui.Pane
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.random.Random

/**
 * 操作をでたらめな順で続け、1つごとに、読みとカーソルと欄が「こうなるはず」という単純な見本と同じかを見る。
 * 見本は、漢字をどう選ぶかは決めない。打っていない字や濁点が増えたり、消えたりしないことを確かめる。
 */
class TypingModelTest {
    private class Field : TextSink {
        var text = ""
        var pending = ""
        var caret: Int? = null
        override fun commit(text: String) { this.text += text; pending = "" }
        override fun setComposing(text: String, focus: IntRange?, caret: Int?) { pending = text; this.caret = caret }
        override fun finishComposing() { text += pending; pending = "" }
        override fun deleteBackward() { text = text.dropLast(1) }
        override fun textBefore(max: Int) = (text + pending).takeLast(max)
        override fun charAfter(): Char? = null
        override fun selectedText() = ""
        override fun deleteBefore(length: Int) { text = text.dropLast(length) }
        override fun wantsCapital() = false
        override fun endsWith(text: String) = this.text.endsWith(text)
        override fun moveCursor(direction: Direction, staysInField: Boolean) = Unit
        override fun pressTab() = Unit
        override fun performEnter() { text += "\n" }
        override fun batch(block: () -> Unit) = block()
    }

    private class Wait : Delay {
        private var block: (() -> Unit)? = null
        override fun start(ms: Long, block: () -> Unit) { this.block = block }
        override fun cancel() { block = null }
        fun pass() { block?.also { block = null }?.invoke() }
    }

    private companion object { val IDLE = setOf(Step.PAUSE, Step.PREVIOUS, Step.READING, Step.KATAKANA, Step.KINDS, Step.MARK) }

    private enum class Step { KANA, MARK, DELETE, LEFT, RIGHT, SPACE, PREVIOUS, ENTER, PAUSE, READING, KATAKANA, KINDS, UNDO }

    private class Run(seed: Int) {
        val random = Random(seed)
        val field = Field()
        val wait = Wait()
        var now = 0L
        val controller = KeyboardController(RustInputEngine().apply { setLive(LiveSettings(true, 250, 1)) }, field, wait) { now }
        val ui get() = controller.uiState
        val done = mutableListOf<String>()

        var reading = ""
        var caret = 0
        /** 直前の確定で消えた読み */
        var undoable: String? = null

        private fun press(action: KeyAction) = controller.onAction(action)

        private fun committed(before: String) {
            check(field.text.startsWith(before) && field.text.length > before.length) { "確定したのに欄が増えない: $before → ${field.text}" }
            undoable = reading
            reading = ""; caret = 0
        }

        private fun insert(c: Char) { reading = reading.take(caret) + c + reading.drop(caret); caret++ }

        fun step() {
            val before = field.text
            val wasConverting = ui.isConverting
            val wasUndoable = undoable
            now += 1_000
            val step = Step.entries.random(random)
            val c = "あかはつやんーが、".random(random)
            done += if (step == Step.KANA) "$c" else step.name
            // 何も起きない操作のあとなら、確定の取り消しはまだできる
            if (reading.isNotEmpty() || step !in IDLE) undoable = null
            when (step) {
                Step.KANA -> { press(KeyAction.Kana("$c")); if (wasConverting) { committed(before); undoable = null }; insert(c) }
                Step.MARK -> {
                    press(KeyAction.Modifier)
                    if (!wasConverting && caret > 0) reading = reading.replaceRange(caret - 1, caret, "${next(reading[caret - 1])}")
                }
                Step.DELETE -> {
                    press(KeyAction.Backspace)
                    if (reading.isEmpty()) return check(before.dropLast(1))
                    if (!wasConverting && caret > 0) { caret--; reading = reading.removeRange(caret, caret + 1) }
                }
                Step.LEFT, Step.RIGHT -> {
                    press(KeyAction.MoveCursor(if (step == Step.LEFT) Direction.LEFT else Direction.RIGHT))
                    if (wasConverting) { committed(before); undoable = null; return check(field.text) }
                    caret = (caret + if (step == Step.LEFT) -1 else 1).coerceIn(0, reading.length)
                }
                Step.SPACE -> {
                    press(KeyAction.Space)
                    if (reading.isEmpty()) return check("$before ")
                    caret = reading.length
                }
                Step.PREVIOUS -> press(KeyAction.PreviousCandidate)
                Step.ENTER -> {
                    press(KeyAction.Enter)
                    if (reading.isEmpty()) return check(before + "\n")
                    // カーソルが途中なら、まず変換して見せる
                    if (caret < reading.length) caret = reading.length else { committed(before); return check(field.text) }
                }
                Step.PAUSE -> wait.pass()
                Step.READING -> press(KeyAction.BackToReading)
                Step.KATAKANA -> { press(KeyAction.Katakana); caret = reading.length }
                Step.KINDS -> {
                    repeat(3) { press(KeyAction.NextKind) }
                    assertEquals(Pane.LETTERS to true, ui.pane to ui.isJapanese)
                }
                Step.UNDO -> {
                    press(KeyAction.UndoCommit)
                    if (wasUndoable != null) { reading = wasUndoable; caret = reading.length; return check(null) }
                }
            }
            check(if (wasConverting && step in listOf(Step.KANA)) field.text else before)
        }

        /** [text] が null なら、欄の中身は見ない */
        private fun check(text: String?) {
            val shown = ui.reading
            assertEquals("読み", reading, shown)
            if (text != null) assertEquals("欄", text, field.text)
            assertEquals("打ちかけがあるか", reading.isNotEmpty(), ui.isComposing)
            if (!ui.isConverting && reading.isNotEmpty()) assertEquals("カーソル", caret, field.caret ?: reading.length)
        }

        private fun next(c: Char): Char {
            val cycle = listOf("かが", "はばぱ", "つっづ", "やゃ", "あぁ").firstOrNull { c in it } ?: return c
            return cycle[(cycle.indexOf(c) + 1) % cycle.length]
        }
    }

    @Test fun `どんな順で操作しても、打った読みが勝手に変わらない`() {
        val failures = (1..600).mapNotNull { seed ->
            val run = Run(seed)
            runCatching { repeat(40) { run.step() } }.exceptionOrNull()?.let { "${run.done.size}手: ${run.done.takeLast(8)}: ${it.message}" }
        }
        assertEquals(failures.sortedBy { it.substringBefore("手").toInt() }.take(6).joinToString("\n"), 0, failures.size)
    }
}
