package app.kanae.ui

import app.kanae.ui.KeyboardLayout.FLICK_KANA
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

    @Test fun `端末と向きで配列が決まる`() {
        assertEquals(FLICK_KANA, chooseLayout(tablet = false, landscape = false, japanese = true, split = null))
        assertEquals(FULL_QWERTY, chooseLayout(tablet = false, landscape = false, japanese = false, split = null))
        assertEquals(SPLIT_QWERTY, chooseLayout(tablet = true, landscape = true, japanese = true, split = null))
        assertEquals(FULL_QWERTY, chooseLayout(tablet = true, landscape = false, japanese = true, split = null))
    }

    @Test fun `手で選んだ配列は向きより優先する`() {
        assertEquals(FULL_QWERTY, chooseLayout(tablet = true, landscape = true, japanese = true, split = false))
        assertEquals(SPLIT_QWERTY, chooseLayout(tablet = true, landscape = false, japanese = true, split = true))
    }

    private fun keys(state: KeyboardUiState, shift: Boolean = false, symbols: Boolean = false) =
        qwertyRows(state, shift, symbols).flatMap { it.left + it.center + it.right }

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
            for (a in listOf(KeyAction.Backspace, KeyAction.Enter, KeyAction.Space, KeyAction.SwitchInputMethod, KeyAction.ToggleSplit)) {
                assertTrue("$layout $symbols $a", a in actions)
            }
        }
    }

    @Test fun `直接入力の欄ではかなへ切り替えられない`() {
        val state = KeyboardUiState(layout = FULL_QWERTY, isJapanese = false, isDirectInput = true)
        assertFalse(KeyAction.ToggleLanguage in keys(state).map { it.action })
    }

    @Test fun `スマートフォンには分割の切り替えを出さない`() {
        assertFalse(KeyAction.ToggleSplit in keys(KeyboardUiState(layout = FULL_QWERTY)).map { it.action })
    }

    @Test fun `分割配列は左右の幅がほぼそろう`() {
        for (row in qwertyRows(KeyboardUiState(layout = SPLIT_QWERTY), shift = false, symbols = false).dropLast(1)) {
            val l = row.left.sumOf { it.weight.toDouble() }
            val r = row.right.sumOf { it.weight.toDouble() }
            assertTrue("$l / $r", abs(l - r) <= 2.0)
        }
    }
}
