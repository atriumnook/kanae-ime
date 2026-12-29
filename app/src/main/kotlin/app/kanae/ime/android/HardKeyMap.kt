package app.kanae.ime.android

import android.view.KeyCharacterMap
import android.view.KeyEvent
import app.kanae.ime.HardCode
import app.kanae.ime.HardKey
import app.kanae.ui.LetterLayout

/** 外付けキーボードのキー。[letters] は選んだ英字の並び。Shift などの修飾キーだけのときと、戻るや音量のように端末が受け持つキーは null */
internal fun hardKeyOf(event: KeyEvent, letters: LetterLayout = LetterLayout.QWERTY): HardKey? {
    if (event.isSystem || KeyEvent.isModifierKey(event.keyCode) || event.keyCode in LOCKS) return null
    // Ctrl などを押していると、そのままでは文字が付かない
    val plain = event.isCtrlPressed || event.isAltPressed || event.isMetaPressed
    val unicode = if (plain) event.getUnicodeChar(0) else event.unicodeChar
    // 次の文字にアクセントを付けるだけのキーは、文字とみなさない
    val char = unicode.takeIf { it > 0 && it and KeyCharacterMap.COMBINING_ACCENT == 0 && it <= Char.MAX_VALUE.code }?.toChar()
    val code = CODES[event.keyCode] ?: if (char != null && !char.isISOControl()) HardCode.CHARACTER else HardCode.OTHER
    // ショートカットは刻印どおりのまま。Ctrl+C などの場所が変わると、指が覚えた位置とずれる
    val moved = if (plain || code != HardCode.CHARACTER) null else moved(event, letters)
    if (moved != null && moved != char) return HardKey(code, moved, event.isShiftPressed, isRemapped = true)
    return HardKey(code, char.takeIf { code == HardCode.CHARACTER }, event.isShiftPressed, event.isCtrlPressed, event.isAltPressed || event.isMetaPressed)
}

/** 押した場所に、[letters] で置いてある文字 */
private fun moved(event: KeyEvent, letters: LetterLayout): Char? {
    val c = LETTERS[event.keyCode]?.let(letters::at) ?: return null
    if (c in 'a'..'z') return if (event.isShiftPressed != event.isCapsLockOn) c.uppercaseChar() else c
    if (!event.isShiftPressed) return c
    // シフトで出る記号は、日本語と英語のキーボードで違う。そのキーがあれば、刻印に合わせる
    val map = event.keyCharacterMap
    val code = SYMBOLS[c]?.takeIf { map.get(it, 0) == c.code }
    return code?.let { map.get(it, KeyEvent.META_SHIFT_ON) }?.takeIf { it > 0 }?.toChar() ?: LetterLayout.shifted(c)
}

private val SYMBOLS = mapOf(
    ',' to KeyEvent.KEYCODE_COMMA, '.' to KeyEvent.KEYCODE_PERIOD, '/' to KeyEvent.KEYCODE_SLASH, ';' to KeyEvent.KEYCODE_SEMICOLON,
    '-' to KeyEvent.KEYCODE_MINUS, '\'' to KeyEvent.KEYCODE_APOSTROPHE,
)

/** 並びを変えられるキーと、その刻印 */
private val LETTERS = ('a'..'z').associateBy { KeyEvent.KEYCODE_A + (it - 'a') } +
    SYMBOLS.filterKeys { it in ",./;" }.entries.associate { (c, code) -> code to c }

private val LOCKS = setOf(KeyEvent.KEYCODE_CAPS_LOCK, KeyEvent.KEYCODE_NUM_LOCK, KeyEvent.KEYCODE_SCROLL_LOCK)

private val CODES = mapOf(
    KeyEvent.KEYCODE_SPACE to HardCode.SPACE,
    KeyEvent.KEYCODE_ENTER to HardCode.ENTER,
    KeyEvent.KEYCODE_NUMPAD_ENTER to HardCode.ENTER,
    KeyEvent.KEYCODE_DEL to HardCode.BACKSPACE,
    KeyEvent.KEYCODE_ESCAPE to HardCode.ESCAPE,
    KeyEvent.KEYCODE_TAB to HardCode.TAB,
    KeyEvent.KEYCODE_DPAD_LEFT to HardCode.LEFT,
    KeyEvent.KEYCODE_DPAD_RIGHT to HardCode.RIGHT,
    KeyEvent.KEYCODE_DPAD_UP to HardCode.UP,
    KeyEvent.KEYCODE_DPAD_DOWN to HardCode.DOWN,
    KeyEvent.KEYCODE_F6 to HardCode.F6,
    KeyEvent.KEYCODE_F7 to HardCode.F7,
    KeyEvent.KEYCODE_F8 to HardCode.F8,
    KeyEvent.KEYCODE_F9 to HardCode.F9,
    KeyEvent.KEYCODE_F10 to HardCode.F10,
    KeyEvent.KEYCODE_HENKAN to HardCode.HENKAN,
    KeyEvent.KEYCODE_MUHENKAN to HardCode.MUHENKAN,
    KeyEvent.KEYCODE_ZENKAKU_HANKAKU to HardCode.LANGUAGE,
    KeyEvent.KEYCODE_LANGUAGE_SWITCH to HardCode.LANGUAGE,
    KeyEvent.KEYCODE_KATAKANA_HIRAGANA to HardCode.JAPANESE,
    KeyEvent.KEYCODE_KANA to HardCode.JAPANESE,
    KeyEvent.KEYCODE_EISU to HardCode.LATIN,
)
