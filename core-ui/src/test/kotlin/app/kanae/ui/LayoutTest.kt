package app.kanae.ui

import app.kanae.ui.KeyboardLayout.FLICK_KANA
import app.kanae.ui.KeyboardLayout.FLICK_LATIN
import app.kanae.ui.KeyboardLayout.FULL_QWERTY
import app.kanae.ui.KeyboardLayout.SPLIT_QWERTY
import app.kanae.ui.KeyboardLayout.WIDE_QWERTY
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LayoutTest {
    @Test fun `600dp以上をタブレットとみなす`() {
        assertFalse(isTablet(360)) // Galaxy S24
        assertFalse(isTablet(599))
        assertTrue(isTablet(600))
        assertTrue(isTablet(800)) // Galaxy Tab S9+
    }

    private fun layout(tablet: Boolean, landscape: Boolean, japanese: Boolean = true, split: SplitMode = SplitMode.LANDSCAPE, qwerty: Boolean = true) =
        chooseLayout(tablet, landscape, japanese, split, qwerty)

    @Test fun `端末と向きと種類で配列が決まる`() {
        for (tablet in listOf(false, true)) for (landscape in listOf(false, true)) {
            assertEquals(FLICK_KANA, layout(tablet, landscape, japanese = true, qwerty = false))
            assertEquals(FLICK_LATIN, layout(tablet, landscape, japanese = false, qwerty = false))
            assertEquals(if (tablet && landscape) SPLIT_QWERTY else FULL_QWERTY, layout(tablet, landscape))
        }
        assertEquals(WIDE_QWERTY, layout(tablet = true, landscape = true, split = SplitMode.NEVER))
        assertEquals(FULL_QWERTY, layout(tablet = true, landscape = false, split = SplitMode.NEVER))
        assertEquals(SPLIT_QWERTY, layout(tablet = true, landscape = false, split = SplitMode.ALWAYS))
        assertEquals(FULL_QWERTY, layout(tablet = false, landscape = false, split = SplitMode.ALWAYS))
    }

    @Test fun `分割の切り替えは、押すたびにいまの向きで見た目が替わる`() {
        for (mode in SplitMode.entries) for (landscape in listOf(false, true)) {
            assertEquals(!mode.splits(landscape), mode.toggled(landscape).splits(landscape))
        }
        assertEquals(SplitMode.LANDSCAPE, SplitMode.LANDSCAPE.toggled(false).toggled(false))
        assertEquals(SplitMode.LANDSCAPE, SplitMode.LANDSCAPE.toggled(true).toggled(true))
    }

    private fun keys(state: KeyboardUiState, shift: Boolean = false, symbols: Boolean = false) =
        qwertyRows(state.copy(shift = if (shift) Shift.ONCE else Shift.OFF), symbols).flatMap { it.left + it.center + it.right }

    /** スマートフォン、縦のタブレット、横のタブレット、分割 */
    private val screens = listOf(FULL_QWERTY to false, FULL_QWERTY to true, WIDE_QWERTY to true, SPLIT_QWERTY to true)
        .map { (layout, tablet) -> KeyboardUiState(layout = layout, isTablet = tablet) }
    private val tablets = screens.filter { it.isTablet }

    /** パスワード欄では、記号まで全部打てないと困る */
    @Test fun `印字できるASCII文字がどの配列でもすべて打てる`() {
        for (screen in screens) {
            val state = screen.copy(isJapanese = false, isDirectInput = true)
            val typed = (keys(state) + keys(state, shift = true) + keys(state, symbols = true))
                .mapNotNull { (it.action as? KeyAction.Character)?.text?.single() }.toSet()
            assertEquals("${screen.layout}", emptyList<Char>(), ('!'..'~').filter { it !in typed })
        }
    }

    @Test fun `どの画面でも削除と改行と切り替えがある`() {
        for (screen in screens) for (symbols in listOf(false, true)) {
            val actions = keys(screen, symbols = symbols).map { it.action }
            for (a in listOf(KeyAction.Backspace, KeyAction.Enter, KeyAction.Space, KeyAction.SwitchKeyboard)) {
                assertTrue("${screen.layout} $symbols $a", a in actions)
            }
        }
    }

    @Test fun `パスワード欄の12キーも、印字できるASCII文字をすべて打て、ほかの字は入らない`() {
        val flicks = (LATIN_KEYS + ASCII_NUMBER_KEYS).flatten() + LATIN_ZERO_KEY + LATIN_PUNCTUATION_KEY
        val typed = flicks.flatMap { key -> listOf(key, key.uppercase()).flatMap { k -> (Direction.entries + null).mapNotNull { k[it] } } }
        assertEquals(('!'..'~').map { "$it" }.toSet(), typed.toSet())
    }

    @Test fun `パスワード欄の数字の画面では、ふだんの画面にもある字の場所を変えない`() {
        for ((usual, ascii) in NUMBER_KEYS.flatten().zip(ASCII_NUMBER_KEYS.flatten())) for (direction in Direction.entries + null) {
            val char = usual[direction] ?: continue
            if (char.single() in '!'..'~') assertEquals(char, ascii[direction])
        }
    }

    @Test fun `地球儀は1つだけで、替わる先がある欄にだけ出る`() {
        for (screen in screens) {
            fun globes(state: KeyboardUiState) = keys(state).filter { it.icon == KeyIcon.GLOBE }.map { it.action to it.description }
            val twelve = listOf<Pair<KeyAction?, String>>(KeyAction.SwitchKeyboard to "12キーとQWERTYの切り替え")
            val language = listOf<Pair<KeyAction?, String>>(KeyAction.SwitchKeyboard to "日本語と英字の切り替え")
            val password = screen.copy(isJapanese = false, isDirectInput = true)
            assertEquals(twelve, globes(screen))
            assertEquals(language, globes(screen.copy(usesQwerty = true)))
            assertEquals(twelve, globes(password))
            // 英字しか打てず、12キーも使わない
            assertEquals(emptyList<Any>(), globes(password.copy(usesQwerty = true)))
            assertEquals(emptyList<Any>(), globes(password.copy(isNumberField = true)))
        }
    }

    @Test fun `空白キーに今の言語が出る`() {
        for (screen in screens) for ((japanese, name) in listOf(true to "日本語", false to "English")) {
            assertTrue(keys(screen.copy(isJapanese = japanese)).filter { it.action == KeyAction.Space }.all { it.label == name })
        }
    }

    @Test fun `テンキーへ戻るキーは、テンキーのある欄にだけ出る`() {
        for (screen in screens) for (keypad in listOf(null, Keypad.NUMBER)) {
            assertEquals("${screen.layout}", keypad != null, KeyAction.ShowPane(Pane.NUMBERS) in keys(screen.copy(keypad = keypad)).map { it.action })
        }
    }

    @Test fun `ふだんの配列を替えるのはツールバーだけで、キーの段には置かない`() {
        for (screen in screens) assertFalse(KeyAction.ToggleQwerty in keys(screen).map { it.action })
    }

    private fun List<KeySpec>.width() = sumOf { it.weight.toDouble() }

    @Test fun `分割配列は、数字、文字、テンキー、パスワードのどれでも、左右が同じ幅になる`() {
        val state = KeyboardUiState(layout = SPLIT_QWERTY, isTablet = true)
        for (s in listOf(state, state.copy(isDirectInput = true, isJapanese = false), state.copy(isDirectInput = true, usesQwerty = true), state.copy(keypad = Keypad.NUMBER))) for (symbols in listOf(false, true)) {
            for (row in qwertyRows(s, symbols)) {
                assertEquals(5.5, row.left.width(), 0.01)
                assertEquals(5.5, row.right.width(), 0.01)
            }
        }
    }

    @Test fun `PCと同じ並びは、どの段も同じ幅で、どの英字の並びでも刻印の場所のとおりに並ぶ`() {
        val state = KeyboardUiState(layout = WIDE_QWERTY, isTablet = true, isJapanese = false)
        for (s in listOf(state, state.copy(isDirectInput = true), state.copy(isDirectInput = true, usesQwerty = true), state.copy(keypad = Keypad.NUMBER))) for (symbols in listOf(false, true)) {
            for (row in qwertyRows(s, symbols)) assertEquals(14.0, row.left.width(), 0.01)
        }
        for (letters in LetterLayout.BUILTIN) {
            val rows = qwertyRows(state, false, letters).map { it.left }
            assertEquals(letters.rows, (1..3).map { row -> rows[row].drop(1).take(10).joinToString("") { it.label } })
        }
    }

    @Test fun `タブレットの日本語は、キーに書いた字がそのまま入る`() {
        val typed = mapOf("ー" to "-", "、" to ",", "。" to ".", "「" to "[", "」" to "]", "〜" to "~", "？" to "?", "！" to "!")
        for (screen in tablets) for (shift in listOf(false, true)) for (symbols in listOf(false, true)) {
            for (key in keys(screen, shift, symbols)) {
                val text = (key.action as? KeyAction.Character)?.text ?: continue
                assertEquals("${screen.layout}", text, typed[key.label] ?: key.label)
                // 書いた字と入る字が違うままのキーを残さない
                assertFalse("${screen.layout} $text", key.label == text && text in typed.values)
            }
        }
    }

    @Test fun `タブレットの日本語は、長音、句読点、疑問符がシフトなしで打てる`() {
        for (screen in tablets) {
            val labels = keys(screen).map { it.label }
            assertTrue("${screen.layout}", labels.containsAll(listOf("ー", "、", "。")))
            assertEquals("${screen.layout}", screen.layout != FULL_QWERTY, "？" in labels)
        }
        fun row(state: KeyboardUiState, i: Int, letters: LetterLayout) = qwertyRows(state, false, letters)[i].let { it.left + it.right }.map { it.label }
        assertEquals("ー", row(tablets[0], 2, LetterLayout.QWERTY).last())
        // Colemak は2段目が埋まっているので、1段目の右端に足す
        assertEquals("ー", row(tablets[0], 1, LetterLayout.BUILTIN.single { it.name == "Colemak" }).last())
    }

    @Test fun `文頭の自動の大文字では、数字や記号を替えない`() {
        val state = KeyboardUiState(layout = WIDE_QWERTY, isTablet = true, isJapanese = false, shift = Shift.ONCE)
        fun labels(auto: Boolean) = qwertyRows(state.copy(isAutoShift = auto), false).flatMap { it.left }.map { it.label }
        assertTrue(labels(true).containsAll(listOf("Q", "1", ",", ";")))
        assertTrue(labels(false).containsAll(listOf("Q", "!", "<", ":")))
    }

    @Test fun `シフト固定のキーは、固定している間だけ目立つ`() {
        fun lock(shift: Shift) = qwertyRows(KeyboardUiState(layout = WIDE_QWERTY, isTablet = true, shift = shift), false).flatMap { it.left }.single { it.action == KeyAction.ShiftLock }
        assertEquals(listOf(KeyStyle.FUNCTION, KeyStyle.FUNCTION, KeyStyle.ACCENT), Shift.entries.map { lock(it).style })
    }

    @Test fun `どの英字の並びも、26字がそろい、画面でも全部打てる`() {
        for (letters in LetterLayout.BUILTIN) {
            assertEquals(letters.name, listOf(10, 10, 10), letters.rows.map { it.length })
            assertEquals(letters.name, 30, letters.rows.joinToString("").toSet().size)
            for (screen in screens) for (shift in listOf(Shift.OFF, Shift.ONCE)) {
                val typed = qwertyRows(screen.copy(shift = shift), false, letters).flatMap { it.left + it.right }.map { it.label }
                val alphabet = if (shift == Shift.OFF) 'a'..'z' else 'A'..'Z'
                assertEquals(letters.name, emptyList<Char>(), alphabet.filter { it.toString() !in typed })
            }
        }
    }

    @Test fun `外付けキーボードの刻印から、その場所の字を引く`() {
        val onishi = LetterLayout.BUILTIN.single { it.name == "大西配列" }
        for (row in 0..2) for (column in 0..9) {
            assertEquals(onishi.rows[row][column], onishi.at(LetterLayout.QWERTY.rows[row][column]))
        }
        assertEquals(null, onishi.at('1'))
        assertEquals('/', LetterLayout.QWERTY.at('/'))
    }

    @Test fun `長押しの記号は、並びを変えても同じ場所にある`() {
        fun holds(letters: LetterLayout) = qwertyRows(KeyboardUiState(layout = FULL_QWERTY), false, letters)[1].left.map { it.hold }
        assertEquals(holds(LetterLayout.QWERTY), holds(LetterLayout.BUILTIN[1]))
        val all = qwertyRows(KeyboardUiState(layout = FULL_QWERTY), false).dropLast(1).flatMap { it.left }.mapNotNull { it.hold }
        assertEquals(all.size, all.toSet().size)
    }
}
