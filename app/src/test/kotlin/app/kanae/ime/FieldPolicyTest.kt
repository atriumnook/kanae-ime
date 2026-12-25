package app.kanae.ime

import app.kanae.bridge.Language
import app.kanae.ui.EnterKind.*
import app.kanae.ui.Keypad
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 数値は android.text.InputType の定数。 */
class FieldPolicyTest {
    @Test fun `パスワード欄は修飾フラグが付いても直接入力になる`() {
        for (variation in listOf(0x80, 0x90, 0xe0)) for (flags in listOf(0, 0x00080000, 0x00020000)) {
            val policy = FieldPolicy.of(0x1 or variation or flags)
            assertTrue("%x %x".format(variation, flags), policy.isDirect && policy.startsInLatin)
        }
    }

    @Test fun `数字の暗証番号も直接入力になる`() = assertTrue(FieldPolicy.of(0x2 or 0x10).isDirect)

    @Test fun `ふつうの欄はかなで始まる`() {
        for (type in listOf(0x1, 0x1 or 0x40, 0x1 or 0x00020000)) assertEquals(FieldPolicy.DEFAULT, FieldPolicy.of(type))
    }

    @Test fun `URLとメールの欄は英字で始まるが変換は使える`() {
        for (variation in listOf(0x10, 0x20, 0xd0)) {
            val policy = FieldPolicy.of(0x1 or variation)
            assertTrue(policy.startsInLatin)
            assertFalse(policy.isDirect)
        }
    }

    @Test fun `未確定文字列を扱えない欄は直接入力になる`() = assertTrue(FieldPolicy.of(0).isDirect)

    @Test fun `学習しないよう頼まれた欄でも変換は使える`() {
        val policy = FieldPolicy.of(0x1, imeOptions = 0x01000000 or 0x3)
        assertTrue(policy.isPrivate)
        assertFalse(policy.isDirect)
        assertFalse(FieldPolicy.of(0x1, imeOptions = 0x3).isPrivate)
    }

    @Test fun `読みの欄は、ほかの目印と並んでいても見分ける`() {
        assertTrue(FieldPolicy.of(0x1, privateOptions = "nm,${FieldPolicy.READING}").isReading)
        assertFalse(FieldPolicy.of(0x1, privateOptions = "${FieldPolicy.READING}s").isReading)
        assertFalse(FieldPolicy.of(0x1).isReading)
    }

    @Test fun `数字と電話の欄はテンキーにする`() {
        assertEquals(Keypad.NUMBER, FieldPolicy.of(0x2 or 0x2000).keypad)
        assertEquals(Keypad.NUMBER, FieldPolicy.of(0x12).keypad)
        assertEquals(Keypad.NUMBER, FieldPolicy.of(0x4).keypad)
        assertEquals(Keypad.PHONE, FieldPolicy.of(0x3).keypad)
        assertEquals(null, FieldPolicy.of(0x81).keypad)
    }

    @Test fun `改行キーは欄の動作に合わせ、改行を求める欄では改行にする`() {
        val kinds = (0..7).map { FieldPolicy.of(0x1, it).enter }
        assertEquals(listOf(NEWLINE, NEWLINE, GO, SEARCH, SEND, NEXT, DONE, PREVIOUS), kinds)
        assertEquals(NEWLINE, FieldPolicy.of(0x1 or 0x20000, 0x40000000 or 6).enter)
    }

    @Test fun `アプリごとに決めた言語で始める。パスワード欄は変えない`() {
        assertTrue(FieldPolicy.DEFAULT.startingIn(Language.ENGLISH).startsInLatin)
        assertFalse(FieldPolicy.of(0x11).startingIn(Language.JAPANESE).startsInLatin)
        assertTrue(FieldPolicy.of(0x11).startingIn(null).startsInLatin)
        assertTrue(FieldPolicy.of(0x81).startingIn(Language.JAPANESE).startsInLatin)
    }
}
