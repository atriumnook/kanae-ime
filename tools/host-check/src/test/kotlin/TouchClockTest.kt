import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import app.kanae.ime.TouchClock
import app.kanae.ui.KeyAction
import app.kanae.ui.KeyboardUiState
import app.kanae.ui.KeyboardView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 計測に使うタッチの時刻を、本物のキーに触れて確かめる */
@OptIn(ExperimentalComposeUiApi::class)
class TouchClockTest {
    private val clock = TouchClock()
    /** キーが動いたときに見えていた、タッチの時刻 */
    private val seen = mutableListOf<Pair<KeyAction, Long?>>()
    private var isShown by mutableStateOf(true)
    private val scene = ImageComposeScene(360, 300, Density(1f)) {
        Box(Modifier.fillMaxSize().background(Color.White)) {
            if (isShown) KeyboardView(KeyboardUiState(), { seen += it to clock.touchedAt }, clock.modifier)
        }
    }
    private var frame = 0L

    private fun render(ms: Long = 16) { frame += ms * 1_000_000; scene.render(frame) }
    private fun touch(type: PointerEventType, at: Offset, time: Long) = scene.sendPointerEvent(type, at, timeMillis = time, type = PointerType.Touch)

    /** 「か」のあたり */
    private val key = Offset(180f, 100f)

    @Test fun `離して入る字は、離した時刻から測る`() {
        render()
        touch(PointerEventType.Press, key, 1_000)
        assertEquals(emptyList<Any>(), seen)
        touch(PointerEventType.Move, key, 1_040)
        touch(PointerEventType.Release, key, 1_075)
        assertEquals(listOf(1_075L), seen.map { it.second })
        assertNull(clock.touchedAt)
        scene.close()
    }

    @Test fun `配り終えたあとは、前のタッチの時刻を残さない`() {
        render()
        for ((n, type) in listOf(PointerEventType.Press, PointerEventType.Move, PointerEventType.Release).withIndex()) {
            touch(type, key, 1_000L + n)
            assertNull("$type のあと", clock.touchedAt)
        }
        scene.close()
    }

    @Test fun `キーを押したことで画面が消えても、タッチの時刻を残さない`() {
        render()
        touch(PointerEventType.Press, key, 1_000)
        isShown = false
        render()
        touch(PointerEventType.Release, key, 1_050)
        assertNull(clock.touchedAt)
        scene.close()
    }
}
