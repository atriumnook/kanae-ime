package app.kanae.ime

import app.kanae.ui.Direction
import app.kanae.ui.Direction.LEFT
import app.kanae.ui.Direction.RIGHT
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CursorStepsTest {
    private val sent = mutableListOf<Direction>()
    private var timeout: (() -> Unit)? = null
    private var waitMs = 0L
    private var isAtEnd = false
    private val steps = CursorSteps(
        object : Delay {
            override fun start(ms: Long, block: () -> Unit) {
                waitMs = ms
                timeout = block
            }
            override fun cancel() { timeout = null }
        },
    ) { direction, staysInField -> (!(isAtEnd && staysInField)).also { if (it) sent += direction } }

    private fun move(vararg directions: Direction) = directions.forEach { steps.move(it, staysInField = true) }

    @Test fun `前の1つが反映されてから、次を送る`() {
        move(LEFT, LEFT, RIGHT)
        assertEquals(listOf(LEFT), sent)
        steps.onMoved()
        assertEquals(listOf(LEFT, LEFT), sent)
        steps.onMoved()
        assertEquals(listOf(LEFT, LEFT, RIGHT), sent)
        assertFalse(steps.isIdle)
        steps.onMoved()
        assertTrue(steps.isIdle)
        assertEquals(null, timeout)
        // 動かしていないときの知らせでは、何も起きない
        steps.onMoved()
        assertEquals(3, sent.size)
    }

    @Test fun `知らせてこない欄では、一度待ったあとは続けて送る`() {
        move(LEFT, LEFT, LEFT)
        assertEquals(200L, waitMs)
        timeout!!()
        assertEquals(List(3) { LEFT }, sent)
        assertTrue(steps.isIdle)
        move(RIGHT, RIGHT)
        assertEquals(5, sent.size)
        // 知らせてきたら、また1つずつにする
        steps.onMoved()
        move(LEFT, LEFT)
        assertEquals(6, sent.size)
    }

    @Test fun `ほかの操作の前には、残りを順番どおりに全部送る`() {
        move(LEFT, RIGHT, LEFT)
        steps.finish()
        assertEquals(listOf(LEFT, RIGHT, LEFT), sent)
        assertTrue(steps.isIdle)
        assertEquals(null, timeout)
    }

    @Test fun `欄の端で送らなかったときは、待たずに次へ進む`() {
        isAtEnd = true
        move(LEFT, LEFT)
        assertTrue(steps.isIdle)
        isAtEnd = false
        move(RIGHT)
        assertEquals(listOf(RIGHT), sent)
    }

    @Test fun `端に着いたあとに残っていた分も、待たずに片づける`() {
        move(LEFT, LEFT, LEFT)
        isAtEnd = true
        steps.onMoved()
        assertEquals(listOf(LEFT), sent)
        assertTrue(steps.isIdle)
    }

    @Test fun `別の欄に移ったら、残りを捨てて、また知らせを待つ`() {
        move(LEFT, LEFT)
        steps.reset()
        assertEquals(listOf(LEFT), sent)
        assertTrue(steps.isIdle)
        assertEquals(null, timeout)
        move(LEFT)
        timeout!!()
        steps.reset()
        sent.clear()
        move(LEFT, LEFT)
        assertEquals(listOf(LEFT), sent)
    }
}
