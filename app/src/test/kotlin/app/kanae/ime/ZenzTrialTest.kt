package app.kanae.ime

import app.kanae.bridge.RustInputEngine
import org.junit.Assert.assertEquals
import org.junit.Test

class ZenzTrialTest {
    @Test fun `一覧を読む`() = assertEquals(
        listOf(ZenzExample("この薬が", "きく"), ZenzExample("", "きょう")),
        ZenzExample.parse("この薬が\tきく\n\n\tきょう\n"),
    )

    private val engine = RustInputEngine()
    private val asked = mutableListOf<Pair<String, (Pair<String, Long>?) -> Unit>>()
    private val trial = ZenzTrial(engine) { _, context, done -> asked += context to done }
    private var state = TrialState()
    private val examples = listOf(ZenzExample("この薬が", "きく"), ZenzExample("", "きょう"))

    @Test fun `文を1つずつ比べる`() {
        trial.start(examples) { state = it }
        assertEquals(listOf("この薬が"), asked.map { it.first })
        asked[0].second("効く" to 40L)
        assertEquals(listOf(ZenzResult("この薬が", "聞く", "効く", 40)), state.results)
        asked[1].second("今日" to 30L)
        assertEquals(2 to false, state.results.size to state.isRunning)
        // エンジンには何も残さない
        assertEquals("", engine.commit().committed)
    }

    @Test fun `打ち始めたら、打った文字に触らない`() {
        trial.start(examples) { state = it }
        trial.stop()
        engine.inputKana("あ")
        asked[0].second("効く" to 40L)
        assertEquals(TrialState(), state)
        assertEquals(1, asked.size)
        assertEquals("あ", engine.commit().committed)
    }

    @Test fun `Zenz を使えないときは、そう出す`() {
        trial.start(examples) { state = it }
        asked[0].second(null)
        assertEquals(TrialState(isFailed = true), state)
    }

    @Test fun `時間は小さい順に数える`() {
        val results = (100L downTo 1).map { ZenzResult("", "", "", it) }
        assertEquals(50L to 95L, results.msWithin(50) to results.msWithin(95))
    }
}
