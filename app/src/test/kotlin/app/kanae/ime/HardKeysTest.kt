package app.kanae.ime

import app.kanae.bridge.Form
import app.kanae.ime.HardCommand.CommitThenPass
import app.kanae.ime.HardCommand.Next
import app.kanae.ime.HardCommand.Pass
import app.kanae.ime.HardCommand.Pick
import app.kanae.ime.HardCommand.Press
import app.kanae.ime.HardCommand.Previous
import app.kanae.ime.HardCommand.Rewrite
import app.kanae.ime.HardCommand.UseLanguage
import app.kanae.ui.KeyAction
import org.junit.Assert.assertEquals
import org.junit.Test

class HardKeysTest {
    private val idle = HardKeyContext()
    private val typing = HardKeyContext(isComposing = true)
    private val converting = typing.copy(isConverting = true)

    private fun char(c: Char) = HardKey(HardCode.CHARACTER, c)
    private fun check(now: HardKeyContext, vararg cases: Pair<HardKey, HardCommand>) {
        for ((key, command) in cases) assertEquals("$key", command, commandFor(key, now))
    }

    @Test fun `パスワード欄では何も受け取らない`() {
        val direct = HardKeyContext(isDirect = true)
        for (code in HardCode.entries) assertEquals(Pass, commandFor(HardKey(code, 'a', ctrl = code == HardCode.SPACE), direct))
    }

    @Test fun `日本語と英字の切り替え`() {
        val toggle = Press(KeyAction.ToggleLanguage)
        for (now in listOf(idle, typing, converting)) check(
            now,
            HardKey(HardCode.LANGUAGE) to toggle, char('`').copy(alt = true) to toggle, HardKey(HardCode.SPACE, ctrl = true) to toggle,
            HardKey(HardCode.JAPANESE) to UseLanguage(true), HardKey(HardCode.LATIN) to UseLanguage(false),
        )
        check(idle, HardKey(HardCode.HENKAN) to UseLanguage(true), HardKey(HardCode.MUHENKAN) to UseLanguage(false))
        val shiftSpace = HardKey(HardCode.SPACE, shift = true)
        check(idle, shiftSpace to Pass)
        check(idle.copy(shiftSpace = true), shiftSpace to toggle)
        // 変換中は、前の候補に戻る方を優先する
        check(converting.copy(shiftSpace = true), shiftSpace to Previous)
    }

    @Test fun `打っていない間は、文字のほかはアプリに渡す`() {
        check(
            idle, char('k') to Press(KeyAction.Character("k")),
            char('c').copy(ctrl = true) to Pass, char('d').copy(alt = true) to Pass,
            HardKey(HardCode.SPACE) to Pass, HardKey(HardCode.ENTER) to Pass, HardKey(HardCode.BACKSPACE) to Pass,
            HardKey(HardCode.LEFT) to Pass, HardKey(HardCode.F7) to Pass, HardKey(HardCode.ESCAPE) to Pass, HardKey(HardCode.OTHER) to Pass,
        )
        check(idle.copy(isJapanese = false), char('k') to Pass)
        check(idle.copy(hasSelection = true), HardKey(HardCode.HENKAN) to Press(KeyAction.Reconvert))
        check(
            idle.copy(canUndoCommit = true),
            HardKey(HardCode.BACKSPACE, ctrl = true) to Press(KeyAction.UndoCommit), HardKey(HardCode.BACKSPACE) to Press(KeyAction.Backspace),
        )
    }

    @Test fun `打っている間`() = check(
        typing, char('a') to Press(KeyAction.Character("a")), HardKey(HardCode.SPACE) to Press(KeyAction.Space),
        HardKey(HardCode.ENTER) to Press(KeyAction.Enter), HardKey(HardCode.ESCAPE) to HardCommand.Cancel,
        HardKey(HardCode.TAB) to Next, HardKey(HardCode.F6) to Rewrite(Form.HIRAGANA), HardKey(HardCode.F7) to Rewrite(Form.KATAKANA),
        HardKey(HardCode.F8) to Rewrite(Form.HALF_KATAKANA), HardKey(HardCode.F9) to Rewrite(Form.FULL_ALPHABET),
        HardKey(HardCode.F10) to Rewrite(Form.HALF_ALPHABET), HardKey(HardCode.MUHENKAN) to Rewrite(Form.NEXT_KANA),
        char('U').copy(ctrl = true) to Rewrite(Form.HIRAGANA), char('t').copy(ctrl = true) to Rewrite(Form.HALF_ALPHABET),
        char('h').copy(ctrl = true) to Press(KeyAction.Backspace), char('m').copy(ctrl = true) to Press(KeyAction.Enter),
        char('s').copy(ctrl = true) to CommitThenPass, char('x').copy(alt = true) to CommitThenPass,
        HardKey(HardCode.LEFT) to CommitThenPass, HardKey(HardCode.OTHER) to CommitThenPass,
    )

    @Test fun `変換中`() {
        check(
            converting, HardKey(HardCode.SPACE) to Next, HardKey(HardCode.HENKAN) to Next, HardKey(HardCode.DOWN) to Next,
            HardKey(HardCode.SPACE, shift = true) to Previous, HardKey(HardCode.TAB, shift = true) to Previous, HardKey(HardCode.UP) to Previous,
            HardKey(HardCode.RIGHT) to Press(KeyAction.FocusSegment(true)), HardKey(HardCode.LEFT) to Press(KeyAction.FocusSegment(false)),
            HardKey(HardCode.RIGHT, shift = true) to Press(KeyAction.ResizeSegment(true)),
            HardKey(HardCode.LEFT, shift = true) to Press(KeyAction.ResizeSegment(false)),
            // 候補を送る前の数字は、続きの文字
            char('3') to Press(KeyAction.Character("3")),
        )
        check(converting.copy(isNumbered = true), char('3') to Pick(3), char('0') to Press(KeyAction.Character("0")), char('a') to Press(KeyAction.Character("a")))
    }
}
