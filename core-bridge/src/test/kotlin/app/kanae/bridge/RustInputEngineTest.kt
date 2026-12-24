package app.kanae.bridge

import app.kanae.bridge.ffi.DictionaryException
import app.kanae.bridge.ffi.InputSession
import app.kanae.bridge.ffi.convertRomaji
import app.kanae.bridge.ffi.coreVersion
import app.kanae.bridge.ffi.detectLanguage
import app.kanae.bridge.ffi.LanguageGuess
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Kotlin から本物の Rust ライブラリを呼び、境界を越えて値が正しく渡ることを確かめる。 */
class RustInputEngineTest {
    private fun InputEngine.type(ascii: String) = ascii.map { inputAscii(it.toString()) }.last()

    @Test fun `関数を呼べる`() {
        assertEquals("0.1.0", coreVersion())
        assertEquals("きょう", convertRomaji("kyou", true).kana)
        assertEquals(LanguageGuess.ENGLISH, detectLanguage("kotlin"))
    }

    @Test fun `ローマ字から候補を選んで確定する`() = RustInputEngine().use { engine ->
        val typed = engine.type("kyou")
        assertEquals("きょう", typed.composing)
        assertEquals(Language.JAPANESE, typed.language)
        assertEquals("今日", typed.candidates.first())
        assertEquals(0, engine.nextCandidate().selected)
        assertEquals("今日", engine.commit().committed)
    }

    @Test fun `フリックのかなと濁点と削除`() = RustInputEngine().use { engine ->
        engine.inputKana("か")
        assertEquals("が", engine.toggleModifier().composing)
        assertEquals("", engine.backspace().composing)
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
