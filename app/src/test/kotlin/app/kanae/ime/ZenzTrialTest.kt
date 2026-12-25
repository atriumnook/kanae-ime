package app.kanae.ime

import app.kanae.bridge.RustInputEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ZenzTrialTest {
    @Test fun `一覧を読む`() = assertEquals(
        listOf(ZenzExample("この薬が", "きく"), ZenzExample("", "きょう")),
        ZenzExample.parse("この薬が\tきく\n\n\tきょう\n"),
    )

    @Test fun `文を変換して、写しを取る`() {
        val engine = RustInputEngine()
        val (before, draft) = ZenzTrial(engine).convert(ZenzExample("この薬が", "きく"))
        assertEquals("聞く", before)
        assertNotNull(draft)
        // エンジンには何も残さない
        assertNull(engine.apply(checkNotNull(draft), listOf("効く")))
        assertEquals("", engine.commit().committed)
    }

    @Test fun `時間は小さい順に数える`() {
        val results = (100L downTo 1).map { ZenzResult("", "", "", it) }
        assertEquals(50L to 95L, results.msWithin(50) to results.msWithin(95))
    }
}
