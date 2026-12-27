package app.kanae.ui

import app.kanae.ui.KeyboardLayout.FLICK_KANA
import app.kanae.ui.KeyboardLayout.FLICK_LATIN
import app.kanae.ui.KeyboardLayout.FULL_QWERTY
import app.kanae.ui.KeyboardLayout.SPLIT_QWERTY
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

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
        assertEquals(FULL_QWERTY, layout(tablet = true, landscape = true, split = SplitMode.NEVER))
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

    /** パスワード欄では QWERTY だけが頼りなので、記号まで全部打てないと困る */
    @Test fun `印字できるASCII文字がどの配列でもすべて打てる`() {
        for (layout in listOf(FULL_QWERTY, SPLIT_QWERTY)) {
            val state = KeyboardUiState(layout = layout, isJapanese = false, isDirectInput = true)
            val typed = (keys(state) + keys(state, shift = true) + keys(state, symbols = true))
                .mapNotNull { (it.action as? KeyAction.Character)?.text?.single() }.toSet()
            assertEquals(emptyList<Char>(), ('!'..'~').filter { it !in typed })
        }
    }

    @Test fun `どの画面でも削除と改行と切り替えがある`() {
        for (layout in listOf(FULL_QWERTY, SPLIT_QWERTY)) for (symbols in listOf(false, true)) {
            val actions = keys(KeyboardUiState(layout = layout, isTablet = true), symbols = symbols).map { it.action }
            for (a in listOf(KeyAction.Backspace, KeyAction.Enter, KeyAction.Space, KeyAction.ToggleLanguage, KeyAction.ToggleSplit)) {
                assertTrue("$layout $symbols $a", a in actions)
            }
        }
    }

    @Test fun `直接入力の欄ではかなや12キーへ切り替えられない`() {
        val state = KeyboardUiState(layout = FULL_QWERTY, isJapanese = false, isDirectInput = true)
        val actions = keys(state).map { it.action }
        assertFalse(KeyAction.ToggleLanguage in actions || KeyAction.ToggleQwerty in actions)
    }

    @Test fun `言語の切り替えは地球儀の1つだけで、空白キーに今の言語が出る`() {
        for (layout in listOf(FULL_QWERTY, SPLIT_QWERTY)) for ((japanese, name) in listOf(true to "日本語", false to "English")) {
            val keys = keys(KeyboardUiState(layout = layout, isTablet = true, isJapanese = japanese))
            assertEquals(listOf(KeyIcon.GLOBE), keys.filter { it.action == KeyAction.ToggleLanguage }.map { it.icon })
            assertTrue(keys.filter { it.action == KeyAction.Space }.all { it.label == name })
        }
    }

    @Test fun `12キーへ戻すキーはスマートフォンだけに出す(タブレットは道具の段)`() {
        assertTrue(KeyAction.ToggleQwerty in keys(KeyboardUiState(layout = FULL_QWERTY)).map { it.action })
        assertFalse(KeyAction.ToggleQwerty in keys(KeyboardUiState(layout = FULL_QWERTY, isTablet = true)).map { it.action })
    }

    @Test fun `スマートフォンには分割の切り替えを出さない`() {
        assertFalse(KeyAction.ToggleSplit in keys(KeyboardUiState(layout = FULL_QWERTY)).map { it.action })
    }

    @Test fun `分割配列は左右の幅がほぼそろう`() {
        for (row in qwertyRows(KeyboardUiState(layout = SPLIT_QWERTY), symbols = false).dropLast(1)) {
            val l = row.left.sumOf { it.weight.toDouble() }
            val r = row.right.sumOf { it.weight.toDouble() }
            assertTrue("$l / $r", abs(l - r) <= 2.0)
        }
    }

    @Test fun `どの英字の並びも、26字がそろい、画面でも全部打てる`() {
        for (letters in LetterLayout.BUILTIN) {
            assertEquals(letters.name, listOf(10, 10, 10), letters.rows.map { it.length })
            assertEquals(letters.name, 30, letters.rows.joinToString("").toSet().size)
            for (shift in listOf(Shift.OFF, Shift.ONCE)) {
                val typed = qwertyRows(KeyboardUiState(layout = FULL_QWERTY, shift = shift), false, letters).flatMap { it.left }.map { it.label }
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
