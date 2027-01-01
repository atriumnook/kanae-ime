package app.kanae.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ToolsTest {
    private val phone = KeyboardUiState()
    private val floating = KeyboardUiState(canFloat = true, isFloating = true)
    private val tablet = KeyboardUiState(isTablet = true, canFloat = true)
    private val split = tablet.copy(layout = KeyboardLayout.SPLIT_QWERTY)

    private fun KeyboardUiState.tools(settings: TypingSettings = TypingSettings()) = Tool.entries.filter { itemOf(it, settings) != null }

    @Test fun `いまの配列と欄で使えるツールだけが出る`() {
        val common = listOf(Tool.CLIPBOARD, Tool.DICTIONARY, Tool.THEME, Tool.SYMBOLS)
        fun with(vararg more: Tool) = (common + more).sorted()
        assertEquals(with(Tool.LAYOUT, Tool.ONE_HAND), phone.tools())
        assertEquals(with(Tool.LAYOUT, Tool.FLOATING), floating.tools())
        assertEquals(with(Tool.LAYOUT, Tool.HOLD, Tool.FLOATING), tablet.tools())
        assertEquals(with(Tool.LAYOUT, Tool.SPLIT, Tool.FLOATING), split.tools())
        // 外付けキーボードの間は、画面のキーの形を変えるものを出さない
        for (state in listOf(phone, floating, tablet, split)) assertEquals(with(), state.copy(isBarOnly = true).tools())
        // パスワードの欄
        val password = phone.copy(isDirectInput = true, isJapanese = false)
        for (layout in listOf(KeyboardLayout.FLICK_LATIN, KeyboardLayout.FULL_QWERTY)) {
            assertEquals(listOf(Tool.LAYOUT, Tool.ONE_HAND, Tool.THEME), password.copy(layout = layout).tools())
            assertEquals(listOf(Tool.ONE_HAND, Tool.THEME), password.copy(layout = layout, keypad = Keypad.NUMBER).tools())
        }
    }

    @Test fun `入れたり切ったりするツールは、いまの状態を見せ、押すと逆になる`() {
        fun item(state: KeyboardUiState, tool: Tool, settings: TypingSettings = TypingSettings()) =
            state.itemOf(tool, settings)!!.let { Triple(it.isOn, it.description, it.action) }
        assertEquals(Triple(false, "片手モードにする", KeyAction.SetHand(Hand.RIGHT)), item(phone, Tool.ONE_HAND))
        for (hand in listOf(Hand.LEFT, Hand.RIGHT)) {
            assertEquals(Triple(true, "片手モードを解除", KeyAction.SetHand(Hand.BOTH)), item(phone, Tool.ONE_HAND, TypingSettings(hand = hand)))
        }
        assertEquals(Triple(true, "両手持ちを解除", KeyAction.ToggleHold), item(tablet, Tool.HOLD, TypingSettings(tabletHold = true)))
        assertEquals(Triple(false, "両手持ちにする", KeyAction.ToggleHold), item(tablet, Tool.HOLD, TypingSettings(tabletHold = false)))
        assertEquals(Triple(false, "フローティングにする", KeyAction.ToggleFloating), item(tablet, Tool.FLOATING))
        assertEquals(Triple(true, "フローティングを解除", KeyAction.ToggleFloating), item(floating, Tool.FLOATING))
        assertEquals(Triple(true, "分割を解除", KeyAction.ToggleSplit), item(split, Tool.SPLIT))
        assertEquals(Triple(false, "分割にする", KeyAction.ToggleSplit), item(tablet.copy(layout = KeyboardLayout.WIDE_QWERTY), Tool.SPLIT))
        assertEquals(false to KeyAction.ShowPane(Pane.CLIPS), item(phone, Tool.CLIPBOARD).let { it.first to it.third })
        assertEquals(true to KeyAction.ShowPane(Pane.LETTERS), item(phone.copy(pane = Pane.CLIPS), Tool.CLIPBOARD).let { it.first to it.third })
        assertEquals(null, item(phone, Tool.THEME).first)
    }
}
