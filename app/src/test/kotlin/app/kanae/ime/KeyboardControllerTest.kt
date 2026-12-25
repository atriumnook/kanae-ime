package app.kanae.ime

import app.kanae.bridge.EngineState
import app.kanae.bridge.InputEngine
import app.kanae.bridge.LiveSettings
import app.kanae.bridge.RustInputEngine
import app.kanae.ui.ConversionStatus
import app.kanae.ui.Direction
import app.kanae.ui.KeyAction
import app.kanae.ui.KeyAction.Backspace
import app.kanae.ui.KeyAction.Character
import app.kanae.ui.KeyAction.ChooseCandidate
import app.kanae.ui.KeyAction.Enter
import app.kanae.ui.KeyAction.FocusSegment
import app.kanae.ui.KeyAction.Kana
import app.kanae.ui.KeyAction.Modifier
import app.kanae.ui.KeyAction.MoveCursor
import app.kanae.ui.KeyAction.ResizeSegment
import app.kanae.ui.KeyAction.Space
import app.kanae.ui.KeyAction.ToggleLanguage
import app.kanae.ui.KeyAction.ToggleQwerty
import app.kanae.ui.KeyAction.ToggleSplit
import app.kanae.ui.KeyboardLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 本物の Rust コアと偽の入力先で、キー操作から画面の文字までを通しで確かめる。 */
class KeyboardControllerTest {
    /** 入力欄のまね。確定済みの文字と、未確定の文字を分けて持つ */
    private class FakeField : TextSink {
        var text = ""
        var pending = ""
        val log = mutableListOf<String>()
        override fun commit(text: String) { this.text += text; pending = "" }
        var focused = ""
        override fun setComposing(text: String, focus: IntRange?) { pending = text; focused = focus?.let(text::substring) ?: "" }
        override fun deleteBackward() { text = text.dropLast(1) }
        override fun endsWith(text: String) = this.text.endsWith(text)
        override fun moveCursor(direction: Direction) { log += "move $direction" }
        override fun performEnter() { log += "enter" }
        override fun batch(block: () -> Unit) = block()
    }

    /** 時計のまね。[fire] で待ち時間が過ぎたことにする */
    private class FakeDelay : Delay {
        var ms: Long? = null
        private var block: () -> Unit = {}
        override fun start(ms: Long, block: () -> Unit) { this.ms = ms; this.block = block }
        override fun cancel() { ms = null }
        fun fire() { checkNotNull(ms) { "何も待っていない" }; ms = null; block() }
    }

    private class SpyEngine(private val inner: InputEngine) : InputEngine by inner {
        var inputs = 0
        val learning = mutableListOf<String>()
        override fun undoLearning() = inner.undoLearning().also { if (it) learning += "undo" }
        override fun save() { learning += "save" }
        override fun setPrivate(isPrivate: Boolean) { learning += if (isPrivate) "private" else "normal" }
        override fun inputKana(kana: String): EngineState { inputs++; return inner.inputKana(kana) }
        override fun inputAscii(text: String): EngineState { inputs++; return inner.inputAscii(text) }
    }

    private val field = FakeField()
    private val saved = mutableListOf<QwertyChoice>()
    private val engine = SpyEngine(RustInputEngine())
    private val delay = FakeDelay()
    private val controller = KeyboardController(engine, field, delay) { saved += it }

    private fun press(vararg actions: KeyAction) = actions.forEach(controller::onAction)
    private fun flick(text: String) = text.forEach { press(Kana(it.toString())) }
    private fun type(text: String) = text.forEach { press(Character(it.toString())) }

    @Test fun `フリックで打って確定する`() {
        flick("きよ"); press(Modifier); flick("う")
        assertEquals("きょう", field.pending)
        assertEquals("今日", controller.uiState.candidates.first().text)
        press(Enter)
        assertEquals("きょう" to "", field.text to field.pending)
        assertTrue(controller.uiState.candidates.isEmpty())
        press(Enter)
        assertEquals(listOf("enter"), field.log)
    }

    @Test fun `空白キーで変換して、続きを打つと確定する`() {
        flick("きょう"); press(Space)
        assertEquals("今日", field.pending)
        flick("は")
        assertEquals("今日" to "は", field.text to field.pending)
    }

    @Test fun `候補をタップして確定する`() {
        flick("ぎっとはぶ"); press(ChooseCandidate(0))
        assertEquals("GitHub" to "", field.text to field.pending)
    }

    @Test fun `日本語と英語を切り替えずに続けて打つ`() {
        type("kyou"); press(Space, Enter)
        type("Kotlin"); press(Space)
        type("de"); press(Enter)
        assertEquals("今日Kotlin で", field.text)
    }

    @Test fun `削除は未確定があればそこから、なければ入力先から消す`() {
        flick("あい"); press(Backspace)
        assertEquals("あ", field.pending)
        press(Backspace)
        assertEquals("", field.pending)
        field.text = "xy"
        press(Backspace)
        assertEquals("x", field.text)
    }

    @Test fun `カーソル移動は未確定を確定してから行う`() {
        flick("あ"); press(MoveCursor(Direction.LEFT))
        assertEquals("あ", field.text)
        assertEquals(listOf("move LEFT"), field.log)
    }

    @Test fun `パスワード欄では変換エンジンに1文字も渡さず候補も出さない`() {
        controller.startField(FieldPolicy.of(0x1 or 0x80))
        type("kyouP@ss1"); press(ToggleLanguage); type("a"); press(Space, Backspace)
        assertEquals("kyouP@ss1a", field.text)
        assertEquals("", field.pending)
        assertEquals(0, engine.inputs)
        assertTrue(controller.uiState.candidates.isEmpty())
        assertEquals(KeyboardLayout.FULL_QWERTY, controller.uiState.layout)
    }

    @Test fun `前の欄の未確定や候補を次の欄へ持ち越さない`() {
        flick("きょう")
        controller.finishField()
        controller.startField(FieldPolicy.DEFAULT)
        assertTrue(controller.uiState.candidates.isEmpty())
        field.pending = ""
        flick("あ")
        assertEquals("あ", field.pending)
    }

    @Test fun `同じ欄のやり直しでは英字のままにし、パスワード欄へ変わったら必ず直接入力にする`() {
        press(ToggleLanguage)
        controller.startField(FieldPolicy.DEFAULT, restarting = true)
        type("ab")
        assertEquals("ab", field.text)
        controller.startField(FieldPolicy.of(0x81), restarting = true)
        type("ka")
        assertEquals("abka", field.text)
        assertEquals(0, engine.inputs)
    }

    @Test fun `画面幅と向きで配列が切り替わる`() {
        controller.setScreen(tablet = true, landscape = true)
        assertEquals(KeyboardLayout.SPLIT_QWERTY, controller.uiState.layout)
        press(ToggleSplit)
        assertEquals(KeyboardLayout.FULL_QWERTY, controller.uiState.layout)
        controller.setScreen(tablet = false, landscape = false)
        assertEquals(KeyboardLayout.FLICK_KANA, controller.uiState.layout)
        press(ToggleLanguage)
        assertEquals(KeyboardLayout.FLICK_LATIN, controller.uiState.layout)
        type("abc")
        assertEquals("abc", field.text)
    }

    @Test fun `言語の切り替えは未確定を確定し、続けて押すと元の言語に戻る`() {
        flick("あ"); press(ToggleLanguage); type("ka"); press(ToggleLanguage)
        assertEquals("あka" to "", field.text to field.pending)
        assertEquals(KeyboardLayout.FLICK_KANA, controller.uiState.layout)
        flick("い")
        assertEquals("い", field.pending)
    }

    @Test fun `12キーとQWERTYの選択は言語ごとに覚えて保存する`() {
        press(ToggleLanguage, ToggleQwerty)
        assertEquals(KeyboardLayout.FULL_QWERTY, controller.uiState.layout)
        press(ToggleLanguage)
        assertEquals(KeyboardLayout.FLICK_KANA, controller.uiState.layout)
        press(ToggleLanguage)
        assertEquals(KeyboardLayout.FULL_QWERTY, controller.uiState.layout)
        assertEquals(listOf(QwertyChoice(latin = true)), saved)
        val reopened = KeyboardController(engine, field, delay, saved.last())
        reopened.onAction(ToggleLanguage)
        assertEquals(KeyboardLayout.FULL_QWERTY, reopened.uiState.layout)
    }

    @Test fun `日本語をQWERTYにするとローマ字で打てる`() {
        press(ToggleQwerty); type("kyou"); press(Space, Enter)
        assertEquals("今日", field.text)
    }

    @Test fun `パスワード欄では12キーを選んでいてもQWERTYになり、選択は変わらない`() {
        press(ToggleLanguage)
        controller.startField(FieldPolicy.of(0x81))
        press(ToggleQwerty)
        assertEquals(KeyboardLayout.FULL_QWERTY, controller.uiState.layout)
        assertTrue(saved.isEmpty())
        controller.startField(FieldPolicy.of(0x1 or 0x20))
        assertEquals(KeyboardLayout.FLICK_LATIN, controller.uiState.layout)
    }

    @Test fun `速く大量に打っても取りこぼさない`() {
        repeat(500) { type("ka") }
        press(Enter)
        assertEquals("か".repeat(500), field.text)
    }

    @Test fun `文節を移って選び、区切りを変えて確定する`() {
        flick("きょうはあめ"); press(Space)
        assertEquals("今日", field.focused)
        press(ResizeSegment(longer = true))
        assertEquals("きょうは", field.focused)
        press(ResizeSegment(longer = false), FocusSegment(forward = true), FocusSegment(forward = true))
        assertEquals("雨", field.focused)
        assertTrue(controller.uiState.isConverting)
        press(ChooseCandidate(1))
        assertEquals("今日は飴" to "", field.text to field.pending)
    }

    @Test fun `文節の候補を選ぶと次の文節へ進む`() {
        flick("きょうはあめ"); press(Space, ChooseCandidate(0))
        assertEquals("" to "は", field.text to field.focused)
    }

    @Test fun `手を止めると自動で変換し、続きを打っても消えない`() {
        engine.setLive(LiveSettings(enabled = true, delayMs = 250, minChars = 3))
        flick("きょ")
        assertEquals(null, delay.ms)
        flick("う")
        assertEquals("きょう", field.pending)
        assertEquals(250L, delay.ms)
        delay.fire()
        assertEquals("今日", field.pending)
        assertEquals("きょう", controller.uiState.reading)
        flick("は")
        assertEquals("今日は", field.pending)
        press(Enter)
        assertEquals("今日は", field.text)
        assertEquals(null, delay.ms)
    }

    @Test fun `欄を離れたら待っていた自動変換をやめる`() {
        engine.setLive(LiveSettings())
        flick("きょう")
        controller.finishField()
        assertEquals(null, delay.ms)
        assertTrue("save" in engine.learning)
    }

    @Test fun `確定した直後の削除だけが学習を取り消す`() {
        flick("きょう"); press(Space, Enter, Backspace, Backspace)
        assertEquals("", field.text)
        assertEquals(listOf("undo"), engine.learning)

        engine.learning.clear()
        flick("きょう"); press(Space, Enter, Space, Backspace, Backspace)
        flick("きょう"); press(Space, Enter, MoveCursor(Direction.LEFT), Backspace)
        // 確定のあと入力先をタップして、別の場所へ動いた
        flick("きょう"); press(Space, Enter); field.text = "別の文"; press(Backspace)
        assertEquals(emptyList<String>(), engine.learning)
    }

    @Test fun `学習しない欄をエンジンに伝え、次の欄で戻す`() {
        controller.startField(FieldPolicy.of(0x1, 0x01000000))
        controller.startField(FieldPolicy.DEFAULT)
        assertEquals(listOf("private", "normal"), engine.learning)
    }

    @Test fun `仮の辞書で動いていることを画面に出す`() {
        assertEquals(ConversionStatus.BUILTIN, controller.uiState.status)
        controller.startField(FieldPolicy.of(0x81))
        assertEquals(null, controller.uiState.status)
    }
}
