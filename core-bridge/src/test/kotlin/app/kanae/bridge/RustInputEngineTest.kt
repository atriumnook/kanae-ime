package app.kanae.bridge

import app.kanae.bridge.ffi.DictionaryException
import app.kanae.bridge.ffi.InputSession
import app.kanae.bridge.ffi.convertRomaji
import app.kanae.bridge.ffi.coreVersion
import app.kanae.bridge.ffi.detectLanguage
import app.kanae.bridge.ffi.LanguageGuess
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Kotlin から本物の Rust ライブラリを呼び、境界を越えて値が正しく渡ることを確かめる。 */
class RustInputEngineTest {
    private fun InputEngine.type(ascii: String) = ascii.map { inputAscii(it.toString()) }.last()

    @Test fun `関数を呼べる`() {
        assertEquals("0.2.0", coreVersion())
        assertEquals("きょう", convertRomaji("kyou", true).kana)
        assertEquals(LanguageGuess.ENGLISH, detectLanguage("kotlin"))
    }

    @Test fun `ローマ字から候補を選んで確定する`() = RustInputEngine().use { engine ->
        val typed = engine.type("kyou")
        assertEquals("きょう", typed.composing)
        assertEquals(Language.JAPANESE, typed.language)
        assertEquals("今日", typed.candidates.first().text)
        assertEquals(0, engine.nextCandidate().selected)
        assertEquals("今日", engine.commit().committed)
    }

    @Test fun `フリックのかなと濁点と削除`() = RustInputEngine().use { engine ->
        engine.inputKana("か")
        assertEquals("が", engine.toggleModifier().composing)
        assertEquals("", engine.backspace().composing)
    }

    @Test fun `文節の範囲と候補の種類が渡る`() = RustInputEngine().use { engine ->
        engine.inputKana("きょうはあめ")
        val first = engine.nextCandidate()
        assertEquals(Phase.CONVERTING, first.phase)
        assertEquals("きょうはあめ", first.reading)
        assertEquals("今日", first.composing.substring(first.focus!!))
        assertNotEquals(first.focus, engine.focusSegment(forward = true).focus)
        engine.reset()
        val correction = engine.inputKana("しゅみれーしょん").candidates.single { it.isCorrection }
        assertEquals("シミュレーション", correction.text)
    }

    @Test fun `文節を直す操作が渡る`() = RustInputEngine().use { engine ->
        engine.inputKana("きょうはあめ")
        val before = engine.nextCandidate().segments
        assertEquals("きょうはあめ", before.joinToString("") { it.reading })
        val shown = engine.previewBoundary(0, 2)
        assertEquals(listOf("きょ", "う" + before[1].reading), shown.map { it.reading })
        val moved = engine.moveBoundary(0, 2)
        assertEquals(shown, moved.segments.take(2))
        assertTrue(moved.canUndoSegments)
        assertEquals("きょう" + before[1].reading, engine.joinSegments(0).segments[0].reading)
        assertEquals("きょう", engine.splitSegment(0, 3).segments[0].reading)
        val focused = engine.focusSegmentAt(0)
        assertEquals(0, focused.focus?.first)
        repeat(3) { engine.undoSegments() }
        val undone = engine.focusSegmentAt(0)
        assertEquals(before to false, undone.segments to undone.canUndoSegments)
    }

    @Test fun `自動変換の設定が渡る`() = RustInputEngine().use { engine ->
        assertEquals(null, engine.inputKana("きょう").liveAfterMs)
        engine.setLive(LiveSettings(enabled = true, delayMs = 180, minChars = 4))
        assertEquals(null, engine.inputKana("").liveAfterMs)
        assertEquals(180L, engine.inputKana("は").liveAfterMs)
        assertEquals(Phase.LIVE, engine.convertLive().phase)
    }

    @Test fun `固定した候補が先頭に出る`() = RustInputEngine().use { engine ->
        engine.inputKana("きょう")
        val pin = engine.pinOf(1)!!
        assertEquals("きょう", pin.reading)
        val first = engine.setPins(listOf(pin)).candidates.first()
        assertEquals(pin.text to true, first.text to first.isPinned)
        assertEquals("今日", engine.setPins(emptyList()).candidates.first().text)
        assertEquals(engine.inputKana("").candidates, engine.forgetCandidate(0).candidates)
    }

    @Test fun `英単語の候補が渡る`() = RustInputEngine().use { engine ->
        val words = engine.suggestEnglish("recieve")
        assertEquals("receive", words.first { it.isCorrection }.text)
        assertTrue("keyboard" in engine.suggestEnglish("keyb").map { it.text })
    }

    @Test fun `ローマ字表を差し替えられる`() = RustInputEngine().use { engine ->
        engine.setRomajiRules(Tables.parseRomaji("q\tん\n"))
        assertEquals("かん", engine.type("kaq").composing)
        engine.reset()
        engine.setRomajiRules(emptyList())
        assertNotEquals("かん", engine.type("kaq").composing)
    }

    @Test fun `表をJSONで書き出して読み戻せる`() {
        val rules = listOf(RomajiRule("kz", "かん"), RomajiRule("nn", "ん", "n"))
        assertEquals(rules, Tables.parseRomaji(Tables.romajiJson(rules)))
        val letters = LetterTable("QWERTY", listOf("qwertyuiop", "asdfghjkl;", "zxcvbnm,./"))
        assertEquals(letters, Tables.parseLetters(Tables.lettersJson(letters)))
        assertEquals(2, assertThrows(BadTableException::class.java) { Tables.parseRomaji("ka\tか\nかな\n") }.line)
        assertEquals(0, assertThrows(BadTableException::class.java) { Tables.parseLetters("{}") }.line)
    }

    @Test fun `Mozcを読めなければ理由を伝えて組み込みの辞書で続ける`() {
        val failures = mutableListOf<Exception>()
        RustInputEngine.withMozc("/nonexistent/libkanae_mozc.so", "/tmp") { failures += it }.use {
            assertEquals(Converter.BUILTIN, it.converter)
            assertEquals("今日", it.inputKana("きょう").candidates.first().text)
        }
        assertEquals(1, failures.size)
    }

    @Test fun `絵文字や長い入力も壊れない`() = RustInputEngine().use { engine ->
        assertEquals("👨‍👩‍👧あ", engine.inputKana("👨‍👩‍👧あ").composing)
        engine.reset()
        val long = "あ".repeat(2_000)
        assertEquals(long, engine.inputKana(long).composing)
    }

    @Test fun `壊れた辞書は例外になる`() {
        assertThrows(DictionaryException::class.java) { InputSession.fromJson("{") }
    }

    /** 端末での値ではないが、境界の往復が1打鍵の予算(16ms)を食わないことの目安にする */
    @Test fun `1打鍵の往復が十分に短い`() = RustInputEngine().use { engine ->
        val word = "kyouhaiitennki"
        repeat(200) { engine.type(word); engine.reset() }
        val nanos = List(200) {
            word.map { c ->
                val start = System.nanoTime()
                engine.inputAscii(c.toString())
                System.nanoTime() - start
            }.also { engine.reset() }
        }.flatten().sorted()
        val p95 = nanos[nanos.size * 95 / 100] / 1_000_000.0
        println("1打鍵の往復 p95 = %.3f ms".format(p95))
        assertTrue("p95 = $p95 ms", p95 < 4.0)
    }
}
