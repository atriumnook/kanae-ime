package app.kanae.ime.android

import android.view.KeyCharacterMap
import android.view.KeyEvent
import app.kanae.ime.HardCode
import app.kanae.ime.HardKey

/** 外付けキーボードのキー。Shift などの修飾キーだけのときと、戻るや音量のように端末が受け持つキーは null */
internal fun hardKeyOf(event: KeyEvent): HardKey? {
    if (event.isSystem || KeyEvent.isModifierKey(event.keyCode) || event.keyCode in LOCKS) return null
    // Ctrl などを押していると、そのままでは文字が付かない
    val plain = event.isCtrlPressed || event.isAltPressed || event.isMetaPressed
    val unicode = if (plain) event.getUnicodeChar(0) else event.unicodeChar
    // 次の文字にアクセントを付けるだけのキーは、文字とみなさない
    val char = unicode.takeIf { it > 0 && it and KeyCharacterMap.COMBINING_ACCENT == 0 && it <= Char.MAX_VALUE.code }?.toChar()
    val code = CODES[event.keyCode] ?: if (char != null && !char.isISOControl()) HardCode.CHARACTER else HardCode.OTHER
    return HardKey(code, char.takeIf { code == HardCode.CHARACTER }, event.isShiftPressed, event.isCtrlPressed, event.isAltPressed || event.isMetaPressed)
}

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
