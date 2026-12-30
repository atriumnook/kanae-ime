package app.kanae.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Test

/** 端末が重く、長押しになった知らせより先に、そのあとの指の動きが届いたとき。画面の試験の道具では、指と画面の時計を分けられない */
@OptIn(ExperimentalComposeUiApi::class, ExperimentalCoroutinesApi::class)
class LateHoldTest {
    private val actions = mutableListOf<KeyAction>()

    /** 空白を [hold] ミリ秒押したまま [path] をたどって離す。[late] 番目まで届いてから、長押しの時間切れになる */
    private fun slide(path: List<Int>, late: Int, isConverting: Boolean = false, hold: Long = 480, up: Int = path.last()): List<KeyAction> {
        actions.clear()
        val dispatcher = StandardTestDispatcher()
        val clock = dispatcher.scheduler
        val cursor = CursorMode().apply { right = 1_000f }
        val scene = ImageComposeScene(1_000, 50, Density(1f), dispatcher) {
            CompositionLocalProvider(LocalCursorMode provides cursor) { SpaceKey({}, { actions += it }, isConverting) }
        }
        fun touch(type: PointerEventType, x: Int, time: Long) {
            scene.sendPointerEvent(type, Offset(500f + x, 25f), timeMillis = time, type = PointerType.Touch)
            clock.runCurrent()
        }
        clock.runCurrent()
        scene.render(0)
        clock.runCurrent()
        touch(PointerEventType.Press, 0, 1_000)
        path.forEachIndexed { i, x ->
            if (i == late) clock.advanceTimeBy(400)
            touch(PointerEventType.Move, x, 1_000 + hold + 16 * i)
        }
        if (late == path.size) clock.advanceTimeBy(400)
        touch(PointerEventType.Release, up, 1_000 + hold + 16 * path.size)
        scene.close()
        return actions.toList()
    }

    private fun held(direction: Direction) = KeyAction.MoveCursor(direction, staysInField = true)

    @Test fun `知らせが遅れても、滑らせた分だけ動く`() {
        val path = (0 downTo -50).toList() + (-49..-25)
        for (late in 0..60) assertEquals("$late", List(3) { held(Direction.LEFT) } + held(Direction.RIGHT), slide(path, late))
    }

    @Test fun `変換中は、読みに戻してから滑らせた分だけ動く`() {
        for (late in 0..60) assertEquals("$late", listOf(KeyAction.BackToReading) + List(3) { held(Direction.LEFT) }, slide((0 downTo -50).toList(), late, isConverting = true))
    }

    @Test fun `長押しになる前に文節を選び始めていたら、遅れて届いた動きも文節を選ぶ`() {
        assertEquals(List(2) { KeyAction.FocusSegment(forward = false) }, slide(listOf(-30, -60), late = 2, isConverting = true, hold = 349))
    }

    @Test fun `長押しとみなすのは、指が350ミリ秒止まってから`() {
        // それより前の動きは、文字の上を滑らせたときと同じ
        assertEquals(listOf(KeyAction.MoveCursor(Direction.LEFT)), slide(listOf(-15), late = 1, hold = 349))
        assertEquals(listOf(held(Direction.LEFT)), slide(listOf(-15), late = 1, hold = 350))
    }

    @Test fun `離した知らせのほうが早く届いても、滑らせた分は動く`() {
        assertEquals(listOf(KeyAction.MoveCursor(Direction.LEFT)), slide(emptyList(), late = 1, up = -15))
    }
}
