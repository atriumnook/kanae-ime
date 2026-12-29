package app.kanae.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class SymbolBookTest {
    private val tsv = "絵文字\t顔\t😀\t🫩\n絵文字\tマーク\t🫩\n顔文字\t笑う\t(^^)\n"

    @Test fun `種類ごとに分類をまとめる`() {
        val book = SymbolBook.parse(tsv)
        assertEquals(listOf("絵文字", "顔文字"), book.kinds.map { it.name })
        assertEquals(listOf("顔", "マーク"), book.kinds[0].groups.map { it.name })
        assertEquals(listOf("(^^)"), book.kinds[1].groups.single().items)
    }

    @Test fun `端末の書体にない絵文字と、空になった分類は出さない`() {
        val book = SymbolBook.parse(tsv) { it == "😀" }
        assertEquals(listOf(SymbolBook.Group("顔", listOf("😀"))), book.kinds[0].groups)
        assertEquals(1, book.kinds[1].groups.size)
    }

    @Test fun `最近使ったものは重ねず、先頭に移して40個まで`() {
        assertEquals(listOf("b", "a"), rememberSymbol(listOf("a", "b"), "b"))
        assertEquals(40, rememberSymbol(List(40) { "$it" }, "x").size)
    }
}
