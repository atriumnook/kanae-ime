package app.kanae.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class SpokenTest {
    @Test fun `小さい字と記号は、聞き分けられる名前で読む`() {
        assertEquals("小さいや", spoken("ゃ"))
        assertEquals("小さいあ", spoken("ぁ"))
        assertEquals("句点", spoken("。"))
        assertEquals("か", spoken("か"))
        assertEquals("km", spoken("km"))
    }
}
