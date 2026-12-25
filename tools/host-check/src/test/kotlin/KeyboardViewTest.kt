import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.kanae.bridge.LiveSettings
import app.kanae.bridge.RustInputEngine
import app.kanae.ime.Delay
import app.kanae.ime.FieldPolicy
import app.kanae.ime.KeyboardController
import app.kanae.ime.TextSink
import app.kanae.ui.CandidateItem
import app.kanae.ui.Direction
import app.kanae.ui.KeyAction
import app.kanae.ui.KeyboardLayout
import app.kanae.ui.KeyboardUiState
import app.kanae.ui.KeyboardView
import app.kanae.ui.kanaeTypography
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

/** 実際に画面を組み立て、指の動きを流し込んで確かめる。 */
class KeyboardViewTest {
    @get:Rule val rule = createComposeRule()

    private val actions = mutableListOf<KeyAction>()
    private var state by mutableStateOf(KeyboardUiState())

    private fun show(initial: KeyboardUiState, widthDp: Int = 360) {
        state = initial
        rule.setContent {
            MaterialTheme { Box(Modifier.width(widthDp.dp)) { KeyboardView(state, { actions += it }) } }
        }
    }

    private fun touch(key: String, block: TouchInjectionScope.() -> Unit) {
        rule.onNodeWithContentDescription(key).performTouchInput(block)
        rule.waitForIdle()
    }

    private fun flick(key: String, dx: Float, dy: Float) = touch(key) {
        down(center)
        repeat(4) { moveBy(Offset(dx / 4, dy / 4)) }
        up()
    }

    @Test fun `タップと4方向のフリック`() {
        show(KeyboardUiState())
        touch("か") { down(center); up() }
        flick("か", -40f, 3f); flick("か", 2f, -40f); flick("か", 40f, 0f); flick("か", 0f, 60f)
        assertEquals("かきくけこ", actions.joinToString("") { (it as KeyAction.Kana).text })
    }

    @Test fun `両手の親指で重ねて打っても両方入る`() {
        show(KeyboardUiState())
        rule.onNodeWithContentDescription("あ").performTouchInput {
            val far = Offset(center.x + width * 2, center.y)
            down(0, center); down(1, far); up(0); up(1)
        }
        rule.waitForIdle()
        assertEquals(listOf(KeyAction.Kana("あ"), KeyAction.Kana("さ")), actions)
    }

    @Test fun `スペースは左右スワイプでカーソル、タップで空白`() {
        show(KeyboardUiState())
        flick("空白", -45f, 0f)
        assertEquals(List(3) { KeyAction.MoveCursor(Direction.LEFT) }, actions)
        actions.clear()
        touch("空白") { down(center); up() }
        assertEquals(listOf<KeyAction>(KeyAction.Space), actions)
    }

    @Test fun `削除は押し続けるとくり返す`() {
        show(KeyboardUiState())
        rule.mainClock.autoAdvance = false
        rule.onNodeWithContentDescription("削除").performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(700)
        rule.onNodeWithContentDescription("削除").performTouchInput { up() }
        rule.mainClock.advanceTimeBy(500)
        assertTrue("${actions.size}", actions.size in 5..9)
        assertTrue(actions.all { it == KeyAction.Backspace })
    }

    @Test fun `シフトは1文字だけ効き、記号へ切り替えられる`() {
        show(KeyboardUiState(layout = KeyboardLayout.FULL_QWERTY, isJapanese = false))
        for (k in listOf("シフト", "G", "h", "記号", "@", "abc", "a")) touch(k) { down(center); up() }
        assertEquals("Gh@a", actions.joinToString("") { (it as KeyAction.Character).text })
    }

    @Test fun `英字の12キーで打ち、シフトは1文字だけ効く`() {
        show(KeyboardUiState(layout = KeyboardLayout.FLICK_LATIN, isJapanese = false))
        touch("シフト") { down(center); up() }
        touch("G") { down(center); up() }
        flick("g", 0f, -40f); flick("t", 0f, 3f); flick("a", 0f, 40f)
        assertEquals("Git2", actions.joinToString("") { (it as KeyAction.Character).text })
    }

    @Test fun `シフトの後に両手の親指で重ねて打っても両方入る`() {
        show(KeyboardUiState(layout = KeyboardLayout.FLICK_LATIN, isJapanese = false))
        touch("シフト") { down(center); up() }
        rule.onNodeWithContentDescription("A").performTouchInput {
            val far = Offset(center.x + width, center.y)
            down(0, center); down(1, far); up(0)
        }
        rule.waitForIdle()
        rule.onNodeWithContentDescription("a").performTouchInput { up(1) }
        rule.waitForIdle()
        assertEquals("Ad", actions.joinToString("") { (it as KeyAction.Character).text })
    }

    @Test fun `地球儀はどの配列でも言語の切り替え、配列キーは12キーとQWERTYの切り替え`() {
        show(KeyboardUiState())
        for (layout in KeyboardLayout.entries) for (japanese in listOf(true, false)) {
            actions.clear()
            state = KeyboardUiState(layout = layout, isJapanese = japanese, isTablet = layout == KeyboardLayout.SPLIT_QWERTY)
            rule.waitForIdle()
            touch("日本語と英字の切り替え") { down(center); up() }
            when (layout) {
                KeyboardLayout.FLICK_KANA, KeyboardLayout.FLICK_LATIN -> touch("QWERTYに切り替え") { down(center); up() }
                KeyboardLayout.FULL_QWERTY -> touch("12キーに切り替え") { down(center); up() }
                KeyboardLayout.SPLIT_QWERTY -> actions += KeyAction.ToggleQwerty
            }
            assertEquals("$layout", listOf(KeyAction.ToggleLanguage, KeyAction.ToggleQwerty), actions)
        }
    }

    /**
     * 書体にない字は端末のフォントで補われ、色つきの絵文字になることがある。
     * 画面の文字はすべて core-ui のソースに直接書いてあるので、そこから集めて調べる。
     */
    @Test fun `キーの字はすべてIBM Plex Sans JPにある`() {
        val fonts = File(System.getProperty("fonts")).listFiles()!!.map { java.awt.Font.createFont(java.awt.Font.TRUETYPE_FONT, it) }
        assertEquals(2, fonts.size)
        val literal = Regex("\"((?:[^\"\\\\]|\\\\.)*)\"")
        val shown = File(System.getProperty("core-ui")).walk().filter { it.extension == "kt" }
            .flatMap { literal.findAll(it.readText()) }
            .flatMap { it.groupValues[1].codePoints().toArray().asSequence() }.toSet()
        assertTrue("集めた字が少なすぎる: ${shown.size}", shown.size > 150)
        val missing = shown.filter { c -> fonts.any { !it.canDisplay(c) } }.map { String(Character.toChars(it)) }
        assertEquals(emptyList<String>(), missing)
    }

    @Test fun `候補をタップすると番号が返る`() {
        show(KeyboardUiState(isComposing = true, candidates = listOf("今日", "京").map(::CandidateItem)))
        rule.onNodeWithText("京").performClick()
        assertEquals(listOf<KeyAction>(KeyAction.ChooseCandidate(1)), actions)
    }

    @Test fun `変換中は矢印が区切り、空白のスワイプが文節の移動になる`() {
        show(KeyboardUiState(isComposing = true, isConverting = true))
        touch("文節を短く") { down(center); up() }
        touch("文節を長く") { down(center); up() }
        flick("空白", 30f, 0f)
        assertEquals(
            listOf(KeyAction.ResizeSegment(longer = false), KeyAction.ResizeSegment(longer = true), KeyAction.FocusSegment(forward = true)),
            actions,
        )
    }

    /** すぐに動かす。画像では、待ったあとの画面を見たい */
    private class NoDelay : Delay {
        override fun start(ms: Long, block: () -> Unit) = block()
        override fun cancel() = Unit
    }

    private fun engine(): RustInputEngine {
        val mozc = System.getenv("KANAE_MOZC_LIBRARY") ?: return RustInputEngine()
        val profile = kotlin.io.path.createTempDirectory("kanae").toString()
        return RustInputEngine.withMozc(mozc, profile) { throw it }
    }

    private class NullSink : TextSink {
        override fun commit(text: String) = Unit
        override fun setComposing(text: String, focus: IntRange?) = Unit
        override fun deleteBackward() = Unit
        override fun endsWith(text: String) = false
        override fun moveCursor(direction: Direction) = Unit
        override fun performEnter() = Unit
        override fun batch(block: () -> Unit) = block()
    }

    /** 本物の状態機械から作った画面を画像にする。目で見て確かめるためのもの */
    @Test fun `画面の画像を書き出す`() {
        val out = File(System.getProperty("screenshots")).apply { mkdirs() }
        val fonts = File(System.getProperty("fonts"))
        val typography = kanaeTypography(
            FontFamily(
                Font(File(fonts, "ibm_plex_sans_jp_regular.ttf"), FontWeight.Normal),
                Font(File(fonts, "ibm_plex_sans_jp_medium.ttf"), FontWeight.Medium),
            ),
        )
        fun shot(name: String, w: Int, h: Int, dark: Boolean, live: Boolean = false, setup: KeyboardController.() -> Unit) {
            val controller = KeyboardController(engine().apply { setLive(LiveSettings(enabled = live)) }, NullSink(), NoDelay())
            controller.setup()
            val scene = ImageComposeScene(w * 2, h * 2, Density(2f)) {
                MaterialTheme(if (dark) darkColorScheme() else lightColorScheme(), typography = typography) {
                    KeyboardView(controller.uiState, {}, keyHeight = if (w >= 600) 54.dp else 52.dp)
                }
            }
            scene.render()
            File(out, "$name.png").writeBytes(scene.render(16_000_000).encodeToData(EncodedImageFormat.PNG)!!.bytes)
            scene.close()
        }
        fun KeyboardController.kana(s: String) = s.forEach { onAction(KeyAction.Kana(it.toString())) }
        fun KeyboardController.type(s: String) = s.forEach { onAction(KeyAction.Character(it.toString())) }
        shot("phone-flick", 360, 272, dark = false) { kana("きょう"); onAction(KeyAction.Space) }
        shot("phone-segments", 360, 272, dark = false) { kana("ここではきものをぬぐ"); onAction(KeyAction.Space); onAction(KeyAction.FocusSegment(true)) }
        shot("phone-live", 360, 272, dark = false, live = true) { kana("きょうはいいてんきですね") }
        shot("phone-correction", 360, 272, dark = true) { kana("しゅみれーしょん") }
        shot("phone-flick-dark", 360, 272, dark = true) { kana("ぎっとはぶ") }
        shot("phone-flick-latin", 360, 272, dark = false) { onAction(KeyAction.ToggleLanguage) }
        shot("phone-qwerty-latin", 360, 324, dark = false) { onAction(KeyAction.ToggleLanguage); onAction(KeyAction.ToggleQwerty) }
        shot("phone-password", 360, 324, dark = false) { startField(FieldPolicy.of(0x81)) }
        shot("tablet-split", 1280, 334, dark = false) { setScreen(tablet = true, landscape = true); type("kyouha") }
        shot("tablet-full", 800, 334, dark = false) { setScreen(tablet = true, landscape = false); type("Kotlin") }
    }
}
