package app.kanae.ime

import app.kanae.bridge.Converter
import app.kanae.bridge.Draft
import app.kanae.bridge.EngineState
import app.kanae.bridge.InputEngine
import app.kanae.bridge.Language
import app.kanae.bridge.LiveSettings
import app.kanae.bridge.Phrase
import app.kanae.bridge.Pin
import app.kanae.bridge.RustInputEngine
import app.kanae.bridge.UserWord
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
import app.kanae.ui.KeyAction.NextKind
import app.kanae.ui.KeyAction.ResizeSegment
import app.kanae.ui.KeyAction.Reconvert
import app.kanae.ui.KeyAction.UndoCommit
import app.kanae.ui.KeyAction.ShowPane
import app.kanae.ui.KeyAction.Literal
import app.kanae.ui.KeyAction.KeepClip
import app.kanae.ui.KeyAction.ForgetClip
import app.kanae.ui.KeyAction.Space
import app.kanae.ui.KeyAction.SwitchKeyboard
import app.kanae.ui.KeyAction.ToggleLanguage
import app.kanae.ui.KeyAction.ToggleQwerty
import app.kanae.ui.KeyAction.ToggleSplit
import app.kanae.ui.EnterKind
import app.kanae.ui.KeyboardLayout
import app.kanae.ui.Keypad
import app.kanae.ui.Pane
import app.kanae.ui.Shift
import app.kanae.ui.Tool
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
        var hasSelection = false
        var capitals = false
        var caretAt: Int? = null
        override fun setComposing(text: String, focus: IntRange?, caret: Int?) { pending = text; caretAt = caret; focused = focus?.let(text::substring) ?: "" }
        override fun finishComposing() { text += pending; pending = "" }
        override fun deleteBackward() { text = text.dropLast(1) }
        override fun textBefore(max: Int) = if (hasSelection) null else (text + pending).takeLast(max)
        var after: Char? = null
        override fun charAfter() = after
        var selected = ""
        override fun selectedText() = selected
        override fun deleteBefore(length: Int) { text = text.dropLast(length) }
        /** 英字の欄のまね: 文頭だけ */
        override fun wantsCapital() = capitals && (text.isEmpty() || text.endsWith(". "))
        override fun endsWith(text: String) = this.text.endsWith(text)
        override fun moveCursor(direction: Direction, staysInField: Boolean) { log += "move $direction" }
        override fun pressTab() { log += "tab" }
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

    /** 言語モデルのまね。[finish] で答えが出たことにする */
    private class FakeCorrector : Corrector {
        var isReady = false
        var context: String? = null
        var limitMs = 0
        private var done: (List<String>) -> Unit = {}
        override fun start(draft: Draft, limitMs: Int, context: () -> String, done: (List<String>) -> Unit): Boolean {
            if (!isReady) return false
            this.context = context(); this.limitMs = limitMs; this.done = done
            return true
        }
        override fun cancel() { context = null }
        fun finish(vararg surfaces: String) { checkNotNull(context) { "何も頼まれていない" }; context = null; done(surfaces.toList()) }
    }

    private class SpyEngine(private val inner: InputEngine) : InputEngine by inner {
        override var converter = inner.converter
        var inputs = 0
        var commits = 0
        val asked = mutableListOf<String>()
        override fun commit() = inner.commit().also { commits++ }
        override fun suggestEnglish(word: String) = inner.suggestEnglish(word).also { asked += word }
        val learning = mutableListOf<String>()
        override fun undoLearning() = inner.undoLearning().also { if (it) learning += "undo" }
        override fun save() { learning += "save" }
        override fun setPrivate(isPrivate: Boolean) { learning += if (isPrivate) "private" else "normal" }
        override fun inputKana(kana: String): EngineState { inputs++; return inner.inputKana(kana) }
        override fun inputAscii(text: String): EngineState { inputs++; return inner.inputAscii(text) }
    }

    private val field = FakeField()
    private val memory = KeyboardMemory.Volatile()
    private var now = 0L
    private val engine = SpyEngine(RustInputEngine())
    private val delay = FakeDelay()
    private val corrector = FakeCorrector()
    private val controller = KeyboardController(engine, field, delay, memory, corrector) { now }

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
        now += 400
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

    @Test fun `打ち間違いがあっても、空白キーは英字のまま確定せずに変換する`() {
        type("kyouhaiitenkdesu"); press(Space)
        assertEquals("", field.text)
        assertTrue(field.pending, field.pending.startsWith("今日は"))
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

    @Test fun `カーソルは打ちかけの読みの中を動き、変換中なら確定してから動く`() {
        flick("あう"); press(MoveCursor(Direction.LEFT))
        assertEquals(Triple("あう", 1, ""), Triple(field.pending, field.caretAt, field.text))
        flick("い")
        assertEquals("あいう" to 2, field.pending to field.caretAt)
        press(MoveCursor(Direction.RIGHT))
        assertEquals(null, field.caretAt)
        press(Space, MoveCursor(Direction.LEFT))
        assertEquals("", field.pending)
        assertEquals(listOf("move LEFT"), field.log)
    }

    @Test fun `確定を続けて押しても、すぐなら改行しない`() {
        flick("あ"); press(Enter, Enter)
        assertEquals("あ" to emptyList<String>(), field.text to field.log)
        now += 400
        press(Enter)
        assertEquals(listOf("enter"), field.log)
    }

    @Test fun `確定してから0_3秒たてば改行し、それより前ならしない`() {
        for ((ms, log) in listOf(299L to emptyList(), 300L to listOf("enter"))) {
            now += 5_000
            field.log.clear()
            flick("あ"); press(Enter)
            now += ms
            press(Enter)
            assertEquals("$ms", log, field.log)
        }
    }

    @Test fun `記号と履歴の画面は確定してから開き、数字の画面は読みを続ける`() {
        for ((pane, isKept) in listOf(Pane.SYMBOLS to false, Pane.CLIPS to false, Pane.NUMBERS to true, Pane.LETTERS to true)) {
            field.text = ""; flick("あ"); press(ShowPane(pane))
            assertEquals("$pane", isKept, controller.uiState.isComposing)
            press(Enter, ShowPane(Pane.LETTERS))
            assertEquals("$pane", "あ", field.text)
        }
    }

    @Test fun `英字から開いた数字の画面も、次は日本語`() {
        press(ToggleLanguage, ShowPane(Pane.NUMBERS))
        assertEquals(false, controller.uiState.isJapanese)
        press(NextKind)
        assertEquals(Pane.LETTERS to true, controller.uiState.pane to controller.uiState.isJapanese)
    }

    @Test fun `変換中にカーソルを動かすと、選んだ変換を学習に渡して確定する`() {
        flick("きょう"); press(Space, MoveCursor(Direction.LEFT))
        assertEquals(1 to "今日", engine.commits to field.text)
    }

    @Test fun `英単語とみなすのは、英字と数字とアポストロフィだけ`() {
        press(ToggleLanguage)
        for (c in "azAZ09'") { field.text = "x-$c"; type("m"); assertEquals("${c}m", engine.asked.last()) }
        for (c in "`{@[/:&(-") { field.text = "x$c"; type("m"); assertEquals("$c", "m", engine.asked.last()) }
    }

    @Test fun `文字の種類は、表示と同じ日本語、英字、数字の順に替わる`() {
        press(NextKind)
        assertEquals(Pane.LETTERS to KeyboardLayout.FLICK_LATIN, controller.uiState.pane to controller.uiState.layout)
        press(NextKind)
        assertEquals(Pane.NUMBERS to true, controller.uiState.pane to controller.uiState.isJapanese)
        press(NextKind)
        assertEquals(KeyboardLayout.FLICK_KANA, controller.uiState.layout)
        // 途中で切り替えても、同じ読みを続けられる
        flick("あ"); press(NextKind, NextKind); flick("3"); press(NextKind); flick("し")
        assertEquals("あ3し" to "", field.pending to field.text)
        // 英字を打つなら、先に確定する
        press(NextKind, Character("a"))
        assertEquals("あ3しa" to "", field.text to field.pending)
    }

    @Test fun `ツールの並びは、知らない名前や数の違う並びなら初めに戻す`() {
        assertEquals(listOf(Tool.THEME, Tool.LAYOUT, Tool.CLIPBOARD, Tool.SYMBOLS), Tool.parse("THEME,LAYOUT,CLIPBOARD,SYMBOLS", Tool.PHONE))
        assertEquals(Tool.PHONE, Tool.parse("THEME,LAYOUT,CLIPBOARD,NONE", Tool.PHONE))
        assertEquals(Tool.PHONE, Tool.parse(null, Tool.PHONE))
    }

    @Test fun `パスワード欄では変換エンジンに1文字も渡さず候補も出さない`() {
        controller.startField(FieldPolicy.of(0x1 or 0x80))
        type("kyouP@ss1"); press(ToggleLanguage); type("a"); press(Space, Backspace)
        assertEquals("kyouP@ss1a", field.text)
        assertEquals("", field.pending)
        assertEquals(0, engine.inputs)
        assertTrue(controller.uiState.candidates.isEmpty())
        assertEquals(KeyboardLayout.FLICK_LATIN, controller.uiState.layout)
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
        assertEquals(KeyboardLayout.WIDE_QWERTY, controller.uiState.layout)
        controller.setScreen(tablet = false, landscape = false)
        assertEquals(KeyboardLayout.FLICK_KANA, controller.uiState.layout)
        press(ToggleLanguage)
        assertEquals(KeyboardLayout.FLICK_LATIN, controller.uiState.layout)
        type("abc")
        assertEquals("abc", field.text)
    }

    @Test fun `シフト固定は、もう一度押すまで続く`() {
        press(ToggleLanguage, KeyAction.ShiftLock); type("AB")
        assertEquals(Shift.LOCKED, controller.uiState.shift)
        press(KeyAction.ShiftLock)
        assertEquals(Shift.OFF, controller.uiState.shift)
    }

    @Test fun `文頭の自動のシフトは、押したシフトと見分けられる`() {
        field.capitals = true
        controller.startField(FieldPolicy.DEFAULT.copy(startsInLatin = true))
        assertEquals(Shift.ONCE to true, controller.uiState.shift to controller.uiState.isAutoShift)
        press(KeyAction.Shift, KeyAction.Shift)
        assertEquals(Shift.ONCE to false, controller.uiState.shift to controller.uiState.isAutoShift)
    }

    @Test fun `Tabは、打っていなければ入力先へ送り、打っている間は次の候補を選ぶ`() {
        press(KeyAction.Tab)
        assertEquals(listOf("tab"), field.log)
        flick("きょう"); press(KeyAction.Tab)
        assertEquals("今日", field.pending)
        assertEquals(listOf("tab"), field.log)
    }

    @Test fun `言語の切り替えは未確定を確定し、続けて押すと元の言語に戻る`() {
        flick("あ"); press(ToggleLanguage); type("ka"); press(ToggleLanguage)
        assertEquals("あka" to "", field.text to field.pending)
        assertEquals(KeyboardLayout.FLICK_KANA, controller.uiState.layout)
        flick("い")
        assertEquals("い", field.pending)
    }

    /** いまの配列と、数字の画面か */
    private fun shown() = controller.uiState.run { layout to (pane == Pane.NUMBERS) }

    @Test fun `地球儀は、日本語の12キーと英語のQWERTYを行き来し、打ちかけは確定する`() {
        flick("あ"); press(SwitchKeyboard)
        assertEquals(KeyboardLayout.FULL_QWERTY to false, controller.uiState.run { layout to isJapanese })
        assertEquals("あ" to "", field.text to field.pending)
        type("ok"); press(SwitchKeyboard); flick("い")
        assertEquals(KeyboardLayout.FLICK_KANA to true, controller.uiState.run { layout to isJapanese })
        assertEquals("あok" to "い", field.text to field.pending)
        // ふだんの配列は変わらない
        assertEquals(false, memory.qwerty)
    }

    @Test fun `英字の12キーや数字の画面からも、地球儀は英語のQWERTYへ移り、次は日本語の12キーに戻る`() {
        for (kinds in 1..2) {
            field.text = ""; flick("あ"); repeat(kinds) { press(NextKind) }; press(SwitchKeyboard)
            assertEquals("$kinds", KeyboardLayout.FULL_QWERTY to false, shown())
            assertEquals("$kinds", Triple("あ", "", false), Triple(field.text, field.pending, controller.uiState.isJapanese))
            press(SwitchKeyboard)
            assertEquals("$kinds", KeyboardLayout.FLICK_KANA to false, shown())
        }
        press(NextKind)
        assertEquals("地球儀で替えたQWERTYは残らない", KeyboardLayout.FLICK_LATIN, controller.uiState.layout)
    }

    @Test fun `ふだんの配列がQWERTYなら、地球儀は日本語と英字の切り替え`() {
        memory.qwerty = true
        for (japanese in listOf(false, true, false)) {
            press(SwitchKeyboard)
            assertEquals(KeyboardLayout.FULL_QWERTY to japanese, controller.uiState.run { layout to isJapanese })
        }
    }

    @Test fun `ツールバーの配列ボタンはふだんの配列を替え、日本語でも英字でも覚えている`() {
        press(ToggleLanguage, ToggleQwerty)
        assertEquals(KeyboardLayout.FULL_QWERTY to true, controller.uiState.run { layout to usesQwerty })
        press(ToggleLanguage)
        assertEquals(KeyboardLayout.FULL_QWERTY, controller.uiState.layout)
        assertEquals(true, memory.qwerty)
        assertEquals(KeyboardLayout.FULL_QWERTY, KeyboardController(engine, field, delay, memory).uiState.layout)
        press(ToggleQwerty)
        assertEquals(KeyboardLayout.FLICK_KANA to false, controller.uiState.layout to memory.qwerty)
    }

    @Test fun `地球儀で出した英語のQWERTYで配列ボタンを押すと、英字の12キーになる`() {
        press(SwitchKeyboard, ToggleQwerty)
        assertEquals(KeyboardLayout.FLICK_LATIN to false, controller.uiState.layout to memory.qwerty)
    }

    @Test fun `次の欄は、地球儀で替えたQWERTYを引き継がない`() {
        press(SwitchKeyboard)
        controller.startField(FieldPolicy.DEFAULT, restarting = true)
        assertEquals("同じ欄", KeyboardLayout.FULL_QWERTY, controller.uiState.layout)
        for ((type, layout) in listOf(0x1 to KeyboardLayout.FLICK_KANA, 0x81 to KeyboardLayout.FLICK_LATIN, 0x11 to KeyboardLayout.FLICK_LATIN)) {
            press(SwitchKeyboard)
            controller.startField(FieldPolicy.of(type))
            assertEquals("$type", layout, controller.uiState.layout)
        }
    }

    @Test fun `タブレットの種類は、浮かせたときとは別に覚える`() {
        controller.setScreen(tablet = true, landscape = true)
        press(ToggleQwerty)
        assertEquals(KeyboardLayout.FLICK_KANA, controller.uiState.layout)
        assertEquals(false to false, memory.tabletQwerty to memory.qwerty)
        press(SwitchKeyboard)
        assertEquals(KeyboardLayout.SPLIT_QWERTY, controller.uiState.layout)
        press(SwitchKeyboard)
        controller.setScreen(tablet = true, landscape = true, floating = true)
        press(ToggleQwerty)
        assertEquals(KeyboardLayout.FULL_QWERTY, controller.uiState.layout)
        controller.setScreen(tablet = true, landscape = true)
        assertEquals(KeyboardLayout.FLICK_KANA, controller.uiState.layout)
        flick("あ"); press(Enter)
        assertEquals("あ", field.text)
    }

    @Test fun `数字のキーがいつも出ているタブレットでは、文字の種類は日本語と英字だけを替え、読みを続ける`() {
        memory.tabletQwerty = false
        controller.setScreen(tablet = true, landscape = true)
        flick("あ"); press(NextKind)
        assertEquals(KeyboardLayout.FLICK_LATIN to false, shown())
        press(NextKind); flick("い")
        assertEquals(KeyboardLayout.FLICK_KANA to false, shown())
        assertEquals("あい", field.pending)
    }

    /**
     * 端末、ふだんの配列、欄の組み合わせごとに、画面に出ているキーだけを押して行ける所を全部回る。
     * 押しても何も替わらないキーと、戻れない画面がないことを確かめる。
     */
    @Test fun `どの欄でも、出ているキーは必ず画面を替え、初めの画面に戻れる`() {
        val fields = mapOf("文章" to 0x1, "URL" to 0x11, "パスワード" to 0x81, "数字" to 0x2, "電話" to 0x3)
        for (tablet in listOf(false, true)) for (qwerty in listOf(false, true)) for ((name, type) in fields) {
            val where = "${if (tablet) "タブレット" else "スマホ"}、QWERTY $qwerty、$name"
            fun replay(path: List<KeyAction>): Triple<KeyboardLayout, Pane, Boolean> {
                memory.qwerty = qwerty; memory.tabletQwerty = qwerty
                controller.setScreen(tablet = tablet, landscape = tablet)
                controller.startField(FieldPolicy.of(type))
                path.forEach(controller::onAction)
                return controller.uiState.run { Triple(layout, pane, isJapanese) }
            }
            /** 画面に出ている切り替えのキー。ツールバーの配列ボタンは、地球儀だけで困らないことを見るため外す */
            fun keys(): List<KeyAction> = controller.uiState.run {
                listOfNotNull(
                    SwitchKeyboard.takeIf { hasGlobe },
                    NextKind.takeIf { (isFlick || pane == Pane.NUMBERS) && !isNumberField && !(isTablet && isDirectInput) },
                    ShowPane(if (pane == Pane.NUMBERS) Pane.LETTERS else Pane.NUMBERS).takeIf { keypad != null },
                )
            }
            val paths = mutableMapOf(replay(emptyList()) to emptyList<KeyAction>())
            val edges = mutableMapOf<Triple<KeyboardLayout, Pane, Boolean>, Set<Triple<KeyboardLayout, Pane, Boolean>>>()
            val queue = ArrayDeque(paths.keys)
            while (queue.isNotEmpty()) {
                val from = queue.removeFirst()
                replay(paths.getValue(from))
                edges[from] = keys().map { key ->
                    val to = replay(paths.getValue(from) + key)
                    assertTrue("$where: $from で $key を押しても替わらない", to != from)
                    if (to !in paths) { paths[to] = paths.getValue(from) + key; queue += to }
                    to
                }.toSet()
            }
            val start = replay(emptyList())
            for (from in paths.keys) {
                val seen = mutableSetOf(from); val next = ArrayDeque(listOf(from))
                while (next.isNotEmpty()) edges.getValue(next.removeFirst()).forEach { if (seen.add(it)) next += it }
                assertTrue("$where: $from から $start に戻れない", start in seen)
            }
            // 文章の欄では、日本語と英字の両方を打てる
            if (type == 0x1 || type == 0x11) assertEquals(where, setOf(true, false), paths.keys.map { it.third }.toSet())
            if (tablet) assertTrue("$where: 数字の画面が重なっている", type in 2..3 || paths.keys.none { it.second == Pane.NUMBERS })
        }
    }

    @Test fun `分割の選択は、閉じても覚えている`() {
        controller.setScreen(tablet = true, landscape = false)
        press(ToggleSplit)
        val reopened = KeyboardController(engine, field, delay, memory).apply { setScreen(tablet = true, landscape = false) }
        assertEquals(KeyboardLayout.SPLIT_QWERTY, reopened.uiState.layout)
    }

    @Test fun `設定で種類を変えると、未確定を確定してすぐに替わる`() {
        flick("あ")
        controller.refreshLayout()
        assertEquals("あ", field.pending)
        memory.qwerty = true
        controller.refreshLayout()
        assertEquals("あ" to "", field.text to field.pending)
        assertEquals(KeyboardLayout.FULL_QWERTY, controller.uiState.layout)
    }

    @Test fun `英語のQWERTYを出したまま設定で種類を変えると、見た目が同じでも地球儀の働きが替わる`() {
        press(SwitchKeyboard)
        memory.qwerty = true
        controller.refreshLayout()
        assertEquals(true, controller.uiState.usesQwerty)
    }

    @Test fun `タブレットの数字の欄は、12キーを選んだときだけテンキーになる`() {
        controller.setScreen(tablet = true, landscape = true)
        controller.startField(FieldPolicy.of(0x2))
        assertEquals(Pane.LETTERS to null, controller.uiState.pane to controller.uiState.keypad)
        memory.tabletQwerty = false
        controller.startField(FieldPolicy.of(0x2))
        assertEquals(Pane.NUMBERS to Keypad.NUMBER, controller.uiState.pane to controller.uiState.keypad)
        controller.startField(FieldPolicy.of(0x81))
        assertEquals(Pane.LETTERS to KeyboardLayout.FLICK_LATIN, controller.uiState.pane to controller.uiState.layout)
    }

    @Test fun `数字の画面のまま、数字のキーがいつもある画面に替わると、文字の画面に戻る`() {
        memory.tabletQwerty = false
        press(ShowPane(Pane.NUMBERS))
        controller.setScreen(tablet = false, landscape = true)
        assertEquals("スマートフォンを横にしただけ", Pane.NUMBERS, controller.uiState.pane)
        controller.setScreen(tablet = true, landscape = true)
        assertEquals("向きや端末の形が替わった", Pane.LETTERS, controller.uiState.pane)
        controller.startField(FieldPolicy.of(0x2))
        memory.tabletQwerty = true
        controller.refreshLayout()
        assertEquals("テンキーの欄で、設定が替わった", Pane.LETTERS, controller.uiState.pane)
    }

    @Test fun `日本語をQWERTYにするとローマ字で打てる`() {
        press(ToggleQwerty); type("kyou"); press(Space, Enter)
        assertEquals("今日", field.text)
    }

    @Test fun `打っている途中で配列を切り替えると、確定してから替わる`() {
        flick("あ"); press(ToggleQwerty)
        assertEquals("あ" to "", field.text to field.pending)
        assertEquals(KeyboardLayout.FULL_QWERTY, controller.uiState.layout)
    }

    @Test fun `パスワード欄もふだんの配列で始まり、ツールバーの配列ボタンで替えられる`() {
        for ((tablet, full) in listOf(false to KeyboardLayout.FULL_QWERTY, true to KeyboardLayout.SPLIT_QWERTY)) for (qwerty in listOf(false, true)) {
            controller.setScreen(tablet = tablet, landscape = tablet)
            memory.qwerty = qwerty; memory.tabletQwerty = qwerty
            controller.startField(FieldPolicy.of(0x81))
            assertEquals(if (qwerty) full else KeyboardLayout.FLICK_LATIN, controller.uiState.layout)
            press(ShowPane(Pane.NUMBERS), ToggleQwerty)
            assertEquals((if (qwerty) KeyboardLayout.FLICK_LATIN else full) to false, shown())
            assertEquals(!qwerty, if (tablet) memory.tabletQwerty else memory.qwerty)
            assertEquals("", field.text)
        }
    }

    @Test fun `パスワード欄でも、地球儀は12キーとQWERTYを行き来し、a1は英字と数字を替える`() {
        controller.startField(FieldPolicy.of(0x81))
        for (next in listOf(SwitchKeyboard to (KeyboardLayout.FULL_QWERTY to false), SwitchKeyboard to (KeyboardLayout.FLICK_LATIN to false),
            NextKind to (KeyboardLayout.FLICK_LATIN to true), NextKind to (KeyboardLayout.FLICK_LATIN to false),
            NextKind to (KeyboardLayout.FLICK_LATIN to true), SwitchKeyboard to (KeyboardLayout.FULL_QWERTY to false))) {
            press(next.first)
            assertEquals(next.second, shown())
            assertEquals(false, controller.uiState.isJapanese)
        }
        assertEquals(false, memory.qwerty)
    }

    @Test fun `パスワード欄の12キーでは、シフトとケータイ打ちも、変換エンジンに渡さず効く`() {
        controller.startField(FieldPolicy.of(0x81))
        press(KeyAction.Shift, Character("A"), KeyAction.Retype(Character("b")), ShowPane(Pane.NUMBERS), Character("1"), Character("~"), Space)
        assertEquals("B1~ ", field.text)
        assertEquals(0, engine.inputs)
        assertEquals(emptyList<Any>(), controller.uiState.candidates)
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

    @Test fun `読みの欄では、手を止めても仮名のままで、前の欄が英字でも日本語で始まる`() {
        engine.setLive(LiveSettings(enabled = true, delayMs = 250, minChars = 3))
        controller.startField(FieldPolicy.DEFAULT)
        press(ToggleLanguage)
        controller.startField(FieldPolicy.DEFAULT.copy(isReading = true), restarting = true)
        flick("きょう")
        assertEquals(null, delay.ms)
        press(Enter)
        assertEquals("きょう", field.text)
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

    @Test fun `変換していない間も読みを見せ、変換すると文節に替わる`() {
        flick("きょう")
        assertEquals("きょう" to 0, controller.uiState.reading to controller.uiState.segments.size)
        press(Space)
        assertEquals("今日" to 0, controller.uiState.segments.single().text to controller.uiState.focusedSegment)
    }

    @Test fun `区切りを引いている間は入力先を変えず、ほかの操作で見せるのをやめる`() {
        flick("きょうはあめ"); press(Space)
        val shown = field.pending
        press(KeyAction.PreviewBoundary(0, 2))
        assertEquals("きょ", controller.uiState.preview?.left?.reading)
        assertEquals(shown, field.pending)
        press(KeyAction.KeepBoundary)
        assertEquals(null, controller.uiState.preview)
        press(KeyAction.PreviewBoundary(0, 2), KeyAction.MoveBoundary(0, 2))
        assertEquals("きょ" to null, controller.uiState.segments[0].reading to controller.uiState.preview)
        assertEquals(1, controller.uiState.focusedSegment)
        assertTrue(field.pending != shown && controller.uiState.canUndoSegments)
        press(KeyAction.UndoSegments)
        assertEquals(shown to false, field.pending to controller.uiState.canUndoSegments)
    }

    @Test fun `1文字ずつ開いた文節は、削除で閉じ、次の削除で読みに戻る`() {
        flick("きょう"); press(Space, KeyAction.OpenSegment(0))
        assertEquals(0, controller.uiState.openedSegment)
        press(Backspace)
        assertEquals(null to "今日", controller.uiState.openedSegment to field.pending)
        press(Backspace)
        assertEquals("きょう", field.pending)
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

    @Test fun `シフトは1文字だけ効き、続けて2回押すと固定になる`() {
        press(ToggleLanguage, KeyAction.Shift); type("A")
        assertEquals(Shift.OFF, controller.uiState.shift)
        press(KeyAction.Shift); now += 200; press(KeyAction.Shift)
        type("BC")
        assertEquals(Shift.LOCKED, controller.uiState.shift)
        press(KeyAction.Shift)
        assertEquals(Shift.OFF, controller.uiState.shift)
    }

    @Test fun `ゆっくり2回押したシフトは元に戻る`() {
        press(KeyAction.Shift); now += 600; press(KeyAction.Shift)
        assertEquals(Shift.OFF, controller.uiState.shift)
    }

    @Test fun `英字の文頭では自動で大文字にし、手で外せる`() {
        field.capitals = true
        press(ToggleLanguage)
        assertEquals(Shift.ONCE, controller.uiState.shift)
        type("H"); controller.onSelectionChanged(); type("i. "); controller.onSelectionChanged()
        assertEquals(Shift.ONCE, controller.uiState.shift)
        press(KeyAction.Shift)
        assertEquals(Shift.OFF, controller.uiState.shift)
    }

    @Test fun `自動の大文字は、カーソルが文中へ動けば外れ、固定には触らない`() {
        field.capitals = true
        press(ToggleLanguage)
        field.text = "abc"; controller.onSelectionChanged()
        assertEquals(Shift.OFF, controller.uiState.shift)
        press(KeyAction.Shift, KeyAction.Shift); controller.onSelectionChanged()
        assertEquals(Shift.LOCKED, controller.uiState.shift)
    }

    @Test fun `日本語とパスワード欄と、設定で切ったときは大文字にしない`() {
        field.capitals = true
        controller.startField(FieldPolicy.DEFAULT)
        assertEquals(Shift.OFF, controller.uiState.shift)
        controller.startField(FieldPolicy.of(0x81))
        assertEquals(Shift.OFF, controller.uiState.shift)
        controller.autoCapitalize = false
        controller.startField(FieldPolicy.of(0x11))
        assertEquals(Shift.OFF, controller.uiState.shift)
    }

    @Test fun `左スワイプの削除は、未確定があれば全部、なければ単語を消す`() {
        field.text = "これは英単語"; flick("きょう"); press(KeyAction.DeleteWord)
        assertEquals("これは英単語" to "", field.text to field.pending)
        press(KeyAction.DeleteWord)
        assertEquals("これは", field.text)
    }

    @Test fun `範囲を選んでいるときの左スワイプは、その範囲だけを消す`() {
        field.text = "abc def"; field.hasSelection = true
        press(KeyAction.DeleteWord)
        assertEquals("abc de", field.text)
    }

    @Test fun `絵文字は未確定を確定してから入れ、最近使ったものの先頭に置く`() {
        flick("あ"); press(KeyAction.Symbol("😀"), KeyAction.Symbol("→"), KeyAction.Symbol("😀"))
        assertEquals("あ😀→😀", field.text)
        assertEquals(listOf("😀", "→"), controller.uiState.recentSymbols)
    }

    @Test fun `学習しない欄で使った絵文字は覚えない`() {
        controller.startField(FieldPolicy.of(0x1, 0x01000000)); press(KeyAction.Symbol("😀"))
        assertEquals("😀" to emptyList<String>(), field.text to memory.recentSymbols)
    }

    @Test fun `数字の画面から打った数字は読みに続き、記号はそのまま確定する`() {
        press(KeyAction.ShowPane(Pane.NUMBERS)); flick("3")
        assertEquals("3", field.pending)
        press(KeyAction.Literal("%"))
        assertEquals("3%" to "", field.text to field.pending)
        assertEquals(Pane.NUMBERS, controller.uiState.pane)
        press(ToggleQwerty)
        assertEquals(Pane.LETTERS, controller.uiState.pane)
    }

    @Test fun `数字の欄はスマートフォンではテンキーで始まり、次の欄では文字に戻る`() {
        controller.startField(FieldPolicy.of(0x3))
        assertEquals(Pane.NUMBERS to Keypad.PHONE, controller.uiState.run { pane to keypad })
        controller.startField(FieldPolicy.DEFAULT)
        assertEquals(Pane.LETTERS, controller.uiState.pane)
        controller.setScreen(tablet = true, landscape = true)
        controller.startField(FieldPolicy.of(0x2))
        assertEquals(Pane.LETTERS, controller.uiState.pane)
    }

    @Test fun `改行キーの動作だけが変わっても、選んでいた画面と言語は保つ`() {
        press(ToggleLanguage, KeyAction.ShowPane(Pane.SYMBOLS))
        controller.startField(FieldPolicy.of(0x1, 4), restarting = true)
        val state = controller.uiState
        assertEquals(Triple(false, Pane.SYMBOLS, EnterKind.SEND), Triple(state.isJapanese, state.pane, state.enter))
    }

    @Test fun `確定を取り消すと、確定する前の候補選びに戻る`() {
        field.text = "前"
        flick("きょう"); press(Space, Enter)
        assertTrue(controller.uiState.canUndoCommit)
        press(UndoCommit)
        assertEquals("前" to "今日", field.text to field.pending)
        assertTrue(controller.uiState.isConverting)
        press(Enter)
        assertEquals("前今日", field.text)
    }

    @Test fun `別の操作をしたか、入力先が変わっていたら、確定の取り消しはしない`() {
        flick("きょう"); press(Space, Enter)
        field.text = "ちがう"
        press(UndoCommit)
        assertEquals("ちがう" to "", field.text to field.pending)
        flick("きょう"); press(Space, Enter, KeyAction.Symbol("→"))
        assertTrue(!controller.uiState.canUndoCommit)
    }

    @Test fun `選んでいる文字を変換し直す`() {
        controller.onSelectionChanged(hasSelection = true)
        assertTrue(controller.uiState.hasSelection)
        field.selected = "今日"
        press(Reconvert)
        assertEquals("今日", field.pending)
        assertTrue(!controller.uiState.hasSelection)
        press(Backspace)
        assertEquals("きょう", field.pending)
    }

    @Test fun `登録した単語と定型文を候補に出す`() {
        engine.setWords(listOf(UserWord("きょう", "京アニ")))
        engine.setPhrases(listOf(Phrase("お世話になっております。", "おせわ"), Phrase("読みなし")))
        flick("きょう")
        assertEquals("京アニ", controller.uiState.candidates.first().text)
        press(Enter); flick("おせわ")
        assertEquals("お世話になっております。", controller.uiState.candidates.first().text)
        press(ChooseCandidate(0))
        assertEquals("きょうお世話になっております。", field.text)
    }

    @Test fun `コピーした文を入れ、定型文にして、消す`() {
        controller.onCopied("一行目\n二行目"); controller.onCopied("消す文")
        press(ShowPane(Pane.CLIPS))
        flick("か"); press(Literal("一行目\n二行目"))
        assertEquals("か一行目\n二行目", field.text)
        press(KeepClip("一行目\n二行目"), ForgetClip("消す文"))
        assertEquals(emptyList<String>(), controller.uiState.clips)
        assertEquals(listOf(Phrase("一行目\n二行目")), memory.phrases)
        assertEquals(listOf("一行目\n二行目"), controller.uiState.phrases)
    }

    @Test fun `パスワード欄では、コピーした文も定型文も取り消しも見せない`() {
        memory.phrases = listOf(Phrase("定型文"))
        controller.onCopied("コピーした文")
        controller.startField(FieldPolicy.of(0x1 or 0x80), hasSelection = true)
        type("a")
        with(controller.uiState) {
            assertEquals(emptyList<String>(), clips + phrases)
            assertTrue(!canUndoCommit && !hasSelection)
        }
    }

    private fun hard(code: HardCode, shift: Boolean = false, ctrl: Boolean = false) = controller.onHardKey(HardKey(code, shift = shift, ctrl = ctrl))
    private fun hardType(text: String) = text.forEach { assertEquals(HardKeyResult.HANDLED, controller.onHardKey(HardKey(HardCode.CHARACTER, it))) }

    @Test fun `外付けキーボードで打って、変換して、前の候補に戻して確定する`() {
        hardType("kyou"); hard(HardCode.SPACE)
        val first = field.pending
        assertEquals("今日", first)
        assertEquals(null, controller.uiState.numberedFrom)
        hard(HardCode.SPACE)
        assertTrue(field.pending != first)
        assertEquals(0, controller.uiState.numberedFrom)
        hard(HardCode.SPACE, shift = true)
        assertEquals(first, field.pending)
        assertEquals(HardKeyResult.HANDLED, hard(HardCode.ENTER))
        assertEquals("今日" to "", field.text to field.pending)
        // 打っていなければ、改行も削除もアプリに任せる
        assertEquals(HardKeyResult.PASS, hard(HardCode.ENTER))
        assertEquals(HardKeyResult.PASS, hard(HardCode.BACKSPACE))
    }

    @Test fun `候補を送ってから、番号で選ぶ`() {
        hardType("kyou"); hard(HardCode.SPACE); hard(HardCode.DOWN)
        val third = controller.uiState.candidates[2].text
        controller.onHardKey(HardKey(HardCode.CHARACTER, '3'))
        assertTrue("$third: ${field.text}${field.pending}", field.text + field.pending == third)
        assertEquals(null, controller.uiState.numberedFrom)
    }

    @Test fun `Escで読みに戻し、もう一度で捨てる`() {
        hardType("kyou"); hard(HardCode.SPACE); hard(HardCode.ESCAPE)
        assertEquals("きょう", field.pending)
        hard(HardCode.ESCAPE)
        assertEquals("" to "", field.text to field.pending)
        assertEquals(HardKeyResult.PASS, hard(HardCode.ESCAPE))
    }

    @Test fun `F6からF10で字の種類を変える`() {
        hardType("kanae")
        val forms = listOf(HardCode.F7 to "カナエ", HardCode.F8 to "ｶﾅｴ", HardCode.F9 to "ｋａｎａｅ", HardCode.F10 to "kanae", HardCode.F10 to "KANAE", HardCode.F6 to "かなえ")
        for ((code, text) in forms) { hard(code); assertEquals(text, field.pending) }
    }

    @Test fun `矢印やCtrlの組み合わせは、確定してからアプリに送り直す`() {
        hardType("a")
        assertEquals(HardKeyResult.RESEND, hard(HardCode.LEFT))
        assertEquals("あ" to "", field.text to field.pending)
        hardType("i")
        assertEquals(HardKeyResult.RESEND, controller.onHardKey(HardKey(HardCode.CHARACTER, 's', ctrl = true)))
        assertEquals("あい", field.text)
    }

    @Test fun `入力先が、確定した文字を未確定に戻していても、次の文字で上書きしない`() {
        fun revive(typed: String) { field.text = ""; field.pending = typed }
        hardType("a"); hard(HardCode.LEFT)
        revive("あ")
        hardType("i")
        assertEquals("あ" to "い", field.text to field.pending)
        hard(HardCode.RIGHT)
        revive("い")
        press(KeyAction.Space)
        assertEquals("い ", field.text)
        // アプリが自分で受け取るキーでも、上書きさせない
        startLatin()
        revive("い")
        assertEquals(HardKeyResult.PASS, controller.onHardKey(HardKey(HardCode.CHARACTER, 'o')))
        assertEquals("い" to "", field.text to field.pending)
    }

    @Test fun `確定した直後のCtrl+Backspaceで打ち直せる。ほかのキーをアプリに渡したら終わり`() {
        hardType("kyou"); hard(HardCode.SPACE); hard(HardCode.ENTER)
        assertTrue(controller.uiState.canUndoCommit)
        assertEquals(HardKeyResult.HANDLED, hard(HardCode.BACKSPACE, ctrl = true))
        assertEquals("" to "今日", field.text to field.pending)
        hard(HardCode.ENTER); hard(HardCode.LEFT)
        assertEquals(false, controller.uiState.canUndoCommit)
        assertEquals(HardKeyResult.PASS, hard(HardCode.BACKSPACE, ctrl = true))
    }

    @Test fun `英字にすると、文字はアプリに任せる`() {
        hardType("a"); hard(HardCode.LANGUAGE)
        assertEquals("あ", field.text)
        assertEquals(false, controller.uiState.isJapanese)
        assertEquals(HardKeyResult.PASS, controller.onHardKey(HardKey(HardCode.CHARACTER, 'a')))
        hard(HardCode.HENKAN)
        assertTrue(controller.uiState.isJapanese)
    }

    @Test fun `外付けキーボードの間は候補バーだけ。画面のキーも出せる`() {
        controller.setHardware(true)
        assertTrue(controller.uiState.isBarOnly)
        press(KeyAction.ToggleKeys)
        assertEquals(false, controller.uiState.isBarOnly)
        controller.setHardware(false); controller.setHardware(true)
        assertTrue(controller.uiState.isBarOnly)
    }

    @Test fun `浮かせている間は、タブレットでもスマートフォンの配列`() {
        controller.setScreen(tablet = true, landscape = true)
        assertEquals(KeyboardLayout.SPLIT_QWERTY, controller.uiState.layout)
        controller.setScreen(tablet = true, landscape = true, floating = true)
        assertEquals(KeyboardLayout.FLICK_KANA, controller.uiState.layout)
        assertTrue(controller.uiState.isFloating && controller.uiState.canFloat)
        controller.setScreen(tablet = false, landscape = false, floating = true)
        assertEquals(false, controller.uiState.isFloating || controller.uiState.canFloat)
    }

    private fun startLatin(policy: FieldPolicy = FieldPolicy.DEFAULT) = controller.startField(policy.copy(startsInLatin = true))
    private val shown get() = controller.uiState.candidates.map { it.text }

    @Test fun `英単語の候補を選ぶと、打ちかけが替わり空白が付く`() {
        startLatin(); field.text = "a "
        type("keyb")
        assertEquals("a keyb", field.text)
        press(ChooseCandidate(shown.indexOf("keyboard")))
        assertEquals("a keyboard ", field.text)
        assertEquals(emptyList<String>(), shown)
        type(".")
        assertEquals("a keyboard.", field.text)
    }

    @Test fun `綴りの訂正は、選んだときだけ当てる`() {
        startLatin(); type("recieve")
        val index = controller.uiState.candidates.indexOfFirst { it.isCorrection }
        assertEquals("receive", shown[index])
        press(Space)
        assertEquals("recieve " to emptyList<String>(), field.text to shown)
    }

    @Test fun `英単語の候補は、別の場所や単語の途中では出さない`() {
        startLatin(); type("keyb")
        assertTrue(shown.isNotEmpty())
        field.text = ""; controller.onSelectionChanged()
        assertEquals(emptyList<String>(), shown)
        field.after = 'x'; type("keyb")
        assertEquals(emptyList<String>(), shown)
    }

    @Test fun `単語の途中かどうかは、後ろの1字が英数字かアポストロフィーかで決まる`() {
        // それぞれの範囲の両端と、文字コードですぐ外側の字
        for ((chars, isInWord) in listOf("azAZ09'" to true, "`{@[/:&( あ" to false)) for (c in chars) {
            field.text = ""; startLatin(); field.after = c; type("keyb")
            assertEquals("後ろが「$c」", isInWord, shown.isEmpty())
        }
    }

    @Test fun `削除が遅れて届いても、残った単語の候補になる`() {
        startLatin(); type("keybx"); press(Backspace)
        controller.onSelectionChanged()
        assertTrue("keyboard" in shown)
    }

    @Test fun `候補を断る欄、メールアドレスの欄、設定で切ったときは英単語を出さない`() {
        for (type in listOf(0x1 or 0x80000, 0x1 or 0x20, 0x1 or 0x80)) {
            field.text = ""; startLatin(FieldPolicy.of(type)); type("keyb")
            assertEquals(emptyList<String>(), shown)
        }
        field.text = ""; controller.suggestsWords = false; startLatin(); type("keyb")
        assertEquals(emptyList<String>(), shown)
    }

    @Test fun `固定した候補は次も先頭に出て、もう一度選ぶと外れる`() {
        flick("きょう")
        assertTrue(controller.uiState.candidates.all { it.canPin && !it.isPinned })
        val second = shown[1]
        press(KeyAction.PinCandidate(1))
        assertEquals(second, shown.first())
        assertEquals(listOf(Pin("きょう", second)), memory.pins)
        press(ChooseCandidate(0)); flick("きょう")
        assertTrue(controller.uiState.candidates.first().let { it.text == second && it.isPinned })
        press(KeyAction.PinCandidate(0))
        assertEquals(emptyList<Pin>(), memory.pins)
        assertEquals("今日", shown.first())
    }

    @Test fun `学習しない欄と定型文では固定できない`() {
        controller.startField(FieldPolicy.of(0x1, 0x01000000)); flick("きょう")
        assertTrue(controller.uiState.candidates.none { it.canPin })
        controller.startField(FieldPolicy.DEFAULT); engine.setPhrases(listOf(Phrase("お世話になります", "おせわ"))); flick("おせわ")
        assertEquals(false, controller.uiState.candidates.first().canPin)
    }

    @Test fun `ケータイ打ちは直前の1文字を替える。大文字は大文字のまま`() {
        engine.setLive(LiveSettings(enabled = true, delayMs = 250, minChars = 1))
        flick("かあ"); press(KeyAction.Retype(Kana("い")))
        assertEquals("かい", field.pending)
        delay.fire(); press(KeyAction.Retype(Kana("う")))
        assertEquals("かう", field.pending)
        press(Enter); startLatin(); type("A"); press(KeyAction.Retype(Character("b")))
        assertEquals("かうB", field.text)
    }

    @Test fun `外付けキーボードの配列を変えたら、英字も自分で入れる`() {
        val key = HardKey(HardCode.CHARACTER, 'l', isRemapped = true)
        startLatin()
        assertEquals(HardKeyResult.HANDLED, controller.onHardKey(key))
        assertEquals(HardKeyResult.PASS, controller.onHardKey(key.copy(ctrl = true)))
        controller.startField(FieldPolicy.of(0x81))
        controller.onHardKey(key)
        assertEquals("ll", field.text)
    }

    // ---- 文脈に合わせた選び直し ----

    @Test fun `前の文に合わせて、見せている変換を選び直す`() {
        corrector.isReady = true
        engine.converter = Converter.MOZC
        field.text = "一行目\n熱があるときは、"
        controller.startField(FieldPolicy.DEFAULT)
        flick("きく")
        // 自動変換を待つ間は、まだ直すものがない
        assertEquals(null, corrector.context)
        press(Space)
        assertEquals("聞く", field.pending)
        assertEquals("一行目\n熱があるときは、", corrector.context)
        assertEquals(ConversionStatus.REFINING, controller.uiState.status)
        corrector.finish("効く")
        assertEquals("効く", field.pending)
        assertEquals(ConversionStatus.REFINED, controller.uiState.status)
        assertEquals(listOf("効く", "聞く"), controller.uiState.candidates.take(2).map { it.text })
        press(Enter)
        assertEquals("一行目\n熱があるときは、効く", field.text)
    }

    @Test fun `答えが出る前に打ったら、選び直しをやめる`() {
        corrector.isReady = true
        flick("きく"); press(Space)
        press(Space)
        assertEquals("効く", field.pending)
        // 自分で選んだので、もう頼まない
        assertEquals(null, corrector.context)
        press(Enter)
        assertEquals("効く", field.text)
    }

    @Test fun `言語モデルを使えなければ、Mozcの変換のまま`() {
        flick("きく"); press(Space)
        assertEquals(null, corrector.context)
        assertTrue(controller.uiState.status != ConversionStatus.REFINING)
    }
}
