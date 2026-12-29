import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.unit.width
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertCountEquals
import app.kanae.ui.CandidateSize
import app.kanae.ime.SettingsStatus
import app.kanae.ime.SettingsScreen
import app.kanae.ime.SettingsActions
import app.kanae.ime.Readiness
import app.kanae.ime.KeyTimer
import app.kanae.ime.AppSettings
import app.kanae.bridge.RomajiRule
import app.kanae.bridge.Language
import app.kanae.ime.TableActions
import app.kanae.ime.LayoutScreen
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.kanae.bridge.LiveSettings
import app.kanae.bridge.Phrase
import app.kanae.bridge.RustInputEngine
import app.kanae.bridge.UserWord
import app.kanae.ime.Delay
import app.kanae.ime.DictionaryScreen
import app.kanae.ime.Entry
import app.kanae.ime.FieldPolicy
import app.kanae.ime.HardCode
import app.kanae.ime.HardKey
import app.kanae.ime.KeyboardController
import app.kanae.ime.TextSink
import app.kanae.ime.UserData
import app.kanae.ui.CandidateItem
import app.kanae.ui.FloatPlace
import app.kanae.ui.Direction
import app.kanae.ui.FloatingKeyboard
import app.kanae.ui.Hand
import app.kanae.ui.KeyAction
import app.kanae.ui.KeyboardLayout
import app.kanae.ui.KeyboardUiState
import app.kanae.ui.KeyboardView
import app.kanae.ui.LetterLayout
import app.kanae.ui.Pane
import app.kanae.ui.QwertyChoice
import app.kanae.ui.SegmentItem
import app.kanae.ui.SplitCenter
import app.kanae.ui.SplitMode
import app.kanae.ui.SymbolBook
import app.kanae.ui.TypingSettings
import app.kanae.ui.chosen
import app.kanae.ui.kanaeTypography
import app.kanae.ui.neutralColors
import app.kanae.ui.onBlack
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import kotlin.math.abs

/** 実際に画面を組み立て、指の動きを流し込んで確かめる。 */
class KeyboardViewTest {
    @get:Rule val rule = createComposeRule()

    private val actions = mutableListOf<KeyAction>()
    private var state by mutableStateOf(KeyboardUiState())
    private var settings by mutableStateOf(TypingSettings())
    private val sink = FakeSink()

    private fun show(initial: KeyboardUiState, widthDp: Int = 360) {
        state = initial
        rule.setContent {
            MaterialTheme { Box(Modifier.width(widthDp.dp)) { KeyboardView(state, { actions += it }) } }
        }
    }

    /** 押したキーを本物の状態機械へ通し、画面の変化まで見る */
    private fun drive(setup: KeyboardController.() -> Unit = {}): KeyboardController {
        val controller = KeyboardController(engine(), sink, NoDelay()).apply(setup)
        rule.setContent {
            MaterialTheme {
                Box(Modifier.width(360.dp)) {
                    KeyboardView(controller.uiState, { actions += it; controller.onAction(it) }, settings = settings, symbols = SYMBOLS)
                }
            }
        }
        return controller
    }

    private fun tap(vararg keys: String) = keys.forEach { touch(it) { down(center); up() } }

    /** 上の段の読みと同じ字の候補もある */
    private fun candidate(text: String) = rule.onNode(hasText(text) and hasClickAction())

    /** performClick はマウスの操作になり、指の操作と混ぜると押した場所が狂う */
    private fun SemanticsNodeInteraction.tap() {
        performTouchInput { down(center); up() }
        rule.waitForIdle()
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

    /** 速く打つと、次のキーに触れてから前のキーを離す。離した順ではなく押した順に入れる */
    @Test fun `重ねて打って後のキーを先に離しても、押した順に入る`() {
        show(KeyboardUiState())
        rule.onNodeWithContentDescription("あ").performTouchInput {
            val far = Offset(center.x + width * 2, center.y)
            down(0, center); down(1, far); up(1); up(0)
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

    private fun spokenActions(key: String) =
        rule.onNodeWithContentDescription(key).fetchSemanticsNode().config.getOrElseNullable(SemanticsActions.CustomActions) { null }.orEmpty()

    private fun speak(key: String, action: String) = rule.runOnIdle { spokenActions(key).single { it.label == action }.action() }

    @Test fun `読み上げのメニューから、滑らせる操作と長押しができる`() {
        show(KeyboardUiState())
        assertEquals(listOf("き", "く", "け", "こ"), spokenActions("か").map { it.label })
        speak("か", "け"); speak("空白", "カーソルを左へ"); speak("削除", "1語消す")
        assertEquals(listOf(KeyAction.Kana("け"), KeyAction.MoveCursor(Direction.LEFT), KeyAction.DeleteWord), actions)
        assertTrue(spokenActions("濁点・半濁点・小文字").isEmpty())
        actions.clear()
        state = KeyboardUiState(layout = KeyboardLayout.FULL_QWERTY, isJapanese = false)
        rule.waitForIdle()
        speak("q", "%")
        assertEquals(listOf(KeyAction.Character("%")), actions)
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
        drive { startField(FieldPolicy.of(0x81)) }
        tap("シフト", "G", "h", "記号", "@", "abc", "a")
        assertEquals("Gh@a", sink.text)
    }

    @Test fun `英字の12キーで打ち、シフトは1文字だけ効く`() {
        drive { onAction(KeyAction.ToggleLanguage) }
        tap("シフト", "G")
        flick("g", 0f, -40f); flick("t", 0f, 3f); flick("a", 0f, 40f)
        assertEquals("Git2", sink.text)
    }

    @Test fun `シフトの後に両手の親指で重ねて打っても両方入る`() {
        drive { onAction(KeyAction.ToggleLanguage) }
        tap("シフト")
        rule.onNodeWithContentDescription("A").performTouchInput {
            val far = Offset(center.x + width, center.y)
            down(0, center); down(1, far); up(0)
        }
        rule.waitForIdle()
        rule.onNodeWithContentDescription("a").performTouchInput { up(1) }
        rule.waitForIdle()
        assertEquals("Ad", sink.text)
    }

    @Test fun `地球儀はどの配列でも言語の切り替え、配列キーは12キーとQWERTYの切り替え`() {
        show(KeyboardUiState())
        for (layout in KeyboardLayout.entries) for (japanese in listOf(true, false)) {
            actions.clear()
            state = KeyboardUiState(layout = layout, isJapanese = japanese, isTablet = layout == KeyboardLayout.SPLIT_QWERTY || layout == KeyboardLayout.WIDE_QWERTY)
            rule.waitForIdle()
            touch("日本語と英字の切り替え") { down(center); up() }
            when (layout) {
                KeyboardLayout.FLICK_KANA, KeyboardLayout.FLICK_LATIN -> touch("QWERTYに切り替え") { down(center); up() }
                KeyboardLayout.FULL_QWERTY -> touch("12キーに切り替え") { down(center); up() }
                KeyboardLayout.SPLIT_QWERTY, KeyboardLayout.WIDE_QWERTY -> actions += KeyAction.ToggleQwerty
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
        rule.onNodeWithText("京").tap()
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

    private class FakeSink : TextSink {
        var text = ""
        override fun commit(text: String) { this.text += text }
        var pending = ""
        override fun setComposing(text: String, focus: IntRange?) { pending = text }
        override fun finishComposing() = Unit
        override fun deleteBackward() { text = text.dropLast(1) }
        override fun textBefore(max: Int) = text.takeLast(max)
        override fun selectedText() = ""
        override fun deleteBefore(length: Int) { text = text.dropLast(length) }
        override fun wantsCapital() = false
        override fun charAfter(): Char? = null
        override fun endsWith(text: String) = this.text.endsWith(text)
        override fun moveCursor(direction: Direction) = Unit
        override fun pressTab() { text += "\t" }
        override fun performEnter() = Unit
        override fun batch(block: () -> Unit) = block()
    }

    private companion object {
        val SYMBOLS = SymbolBook.parse(File(System.getProperty("core-ui")).resolve("../../../../app/src/main/assets/symbols.tsv").canonicalFile.readText())
    }

    @Test fun `削除を左へ滑らせると単語ごとに消し、短いタップは1文字`() {
        drive { sink.text = "今日は学校に行く" }
        flick("削除", -35f, 0f)
        assertEquals("今日は学校に", sink.text)
        flick("削除", -65f, 0f)
        assertEquals("", sink.text)
        sink.text = "abc"
        tap("削除")
        assertEquals("ab", sink.text)
    }

    private fun hold(key: String) {
        rule.mainClock.autoAdvance = false
        rule.onNodeWithContentDescription(key).performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(600)
        // 長押しで画面が替わり、押したものがなくなることもある
        rule.onRoot().performTouchInput { up() }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
    }

    @Test fun `QWERTYのキーは長押しで記号、設定で切ると文字のまま`() {
        drive { startField(FieldPolicy.of(0x81)) }
        hold("q"); tap("q"); hold("a")
        assertEquals("%q@", sink.text)
        settings = settings.copy(holdSymbols = false)
        rule.waitForIdle()
        hold("q")
        assertEquals("%q@q", sink.text)
    }

    @Test fun `ケータイ打ちは同じキーで次の字、時間がたつと新しい字`() {
        settings = settings.copy(multiTap = true)
        drive()
        tap("か", "か", "か", "さ")
        assertEquals("くさ", sink.pending)
        rule.mainClock.advanceTimeBy(100)
        Thread.sleep(1_100)
        tap("さ")
        assertEquals("くささ", sink.pending)
    }

    @Test fun `候補を長押しすると、固定と学習の削除が選べる`() {
        val controller = drive()
        flick("か", -40f, 0f)
        val word = controller.uiState.candidates[1].text
        candidate(word).performTouchInput { longClick() }
        rule.waitForIdle()
        rule.onNodeWithText("先頭に固定").tap()
        assertEquals(word, controller.uiState.candidates.first().text)
        candidate(word).performTouchInput { longClick() }
        rule.waitForIdle()
        rule.onNodeWithText("固定を解除").tap()
        assertTrue(controller.uiState.candidates.none { it.isPinned })
    }

    @Test fun `数字の画面へ移って打ち、文字へ戻る`() {
        drive()
        tap("数字に切り替え", "1", "0", "文字に戻る", "確定")
        assertEquals("10", sink.text)
        tap("数字に切り替え")
        flick("2", -40f, 0f)
        assertEquals("10¥", sink.text)
    }

    @Test fun `電話番号の欄は最初からテンキー`() {
        drive { startField(FieldPolicy.of(0x3)) }
        tap("0", "9", "#")
        assertEquals("09#", sink.text)
    }

    @Test fun `絵文字を続けて選び、次に開くと最近使ったものに並ぶ`() {
        drive()
        tap("絵文字・顔文字・記号")
        rule.onNodeWithText("😀").tap(); rule.onNodeWithText("😃").tap()
        rule.onNodeWithText("顔文字").tap(); rule.onNodeWithText("(^^)").tap()
        assertEquals("😀😃(^^)", sink.text)
        tap("文字に戻る", "絵文字・顔文字・記号")
        rule.onNodeWithText("😃").tap()
        assertEquals("😀😃(^^)😃", sink.text)
    }

    @Test fun `候補を広げて選ぶと、キーに戻る`() {
        drive { "きょう".forEach { onAction(KeyAction.Kana(it.toString())) } }
        rule.onNodeWithContentDescription("候補をすべて見る").tap()
        // 候補バーにも同じ候補が残っているので、一覧の中のほうを押す
        rule.onAllNodesWithText("京").onLast().tap()
        assertEquals("京", sink.text)
        rule.onNodeWithContentDescription("あ").assertExists()
    }

    /** 組み込みの辞書では、文節は1文字ずつではなく語ごとに分かれる */
    private fun segments(reading: String): KeyboardController = drive {
        reading.forEach { onAction(KeyAction.Kana(it.toString())) }
        onAction(KeyAction.Space)
    }

    private fun KeyboardController.readings() = uiState.segments.map { it.reading }

    private fun boundary(controller: KeyboardController, index: Int) =
        rule.onNodeWithContentDescription("「${controller.readings()[index]}」と「${controller.readings()[index + 1]}」の区切り", substring = true)

    @Test fun `文節の区切りを、引いて動かし、押してつなぎ、元に戻す`() {
        val controller = segments("きょうはあめ")
        val before = controller.readings()
        assertTrue("$before", before.size > 1)
        boundary(controller, 0).performTouchInput { down(center); moveBy(Offset(-10.dp.toPx(), 0f)) }
        rule.waitForIdle()
        val preview = controller.uiState.preview!!
        assertEquals(before[0].dropLast(1) to before[0].takeLast(1) + before[1], preview.left.reading to preview.right.reading)
        // 離すまで、並びは変わらない
        assertEquals(before, controller.readings())
        rule.onAllNodesWithText(preview.right.reading).assertCountEquals(if (preview.right.text == preview.right.reading) 2 else 1)
        boundary(controller, 0).performTouchInput { moveBy(Offset(10.dp.toPx(), 0f)); up() }
        rule.waitForIdle()
        assertEquals(before to null, controller.readings() to controller.uiState.preview)

        boundary(controller, 0).performTouchInput { down(center); moveBy(Offset(-10.dp.toPx(), 0f)); up() }
        rule.waitForIdle()
        assertEquals(preview.left to preview.right, controller.uiState.segments[0] to controller.uiState.segments[1])
        assertEquals(1, controller.uiState.focusedSegment)
        boundary(controller, 0).tap()
        assertEquals(before[0] + before[1], controller.readings()[0])
        repeat(2) { tap("1つ前に戻す") }
        assertEquals(before, controller.readings())
        rule.onNodeWithContentDescription("1つ前に戻す").assertDoesNotExist()
    }

    @Test fun `文節を長押しして開き、押した所で分ける`() {
        val controller = segments("きょう")
        val name = "文節 ${controller.uiState.segments.single().text}"
        rule.waitForIdle()
        hold(name)
        // 長押しの指を離しただけでは分けない
        assertEquals(0, controller.uiState.openedSegment)
        tap("分けるのをやめる")
        assertEquals(null, controller.uiState.openedSegment)
        hold(name); tap("削除")
        assertEquals(null to listOf("きょう"), controller.uiState.openedSegment to controller.readings())
        hold(name); tap("「き」と「ょう」に分ける")
        assertEquals(listOf("き", "ょう"), controller.readings())
    }

    @Test fun `文節を押すと、その候補が出て、選んでもほかの文節へ進まない`() {
        val controller = segments("きょうはあめ")
        val last = controller.uiState.segments.lastIndex
        rule.onNodeWithContentDescription("候補をすべて見る").tap()
        tap("文節 ${controller.uiState.segments[last].text}")
        rule.onNodeWithContentDescription("候補をすべて見る").assertExists()
        assertEquals(last, controller.uiState.focusedSegment)
        val other = controller.uiState.candidates[1].text
        candidate(other).tap()
        assertEquals(last to other, controller.uiState.focusedSegment to controller.uiState.segments[last].text)
        // 並びは動かず、先頭の候補にすぐ戻せる
        val first = controller.uiState.candidates[0].text
        candidate(first).assertIsDisplayed()
        candidate(first).tap()
        assertEquals(first, controller.uiState.segments[last].text)
        assertEquals("", sink.text)
    }

    @Test fun `選んだ文節が見える所まで送る`() {
        val controller = segments("きょうはあめ".repeat(4))
        val last = controller.uiState.segments.lastIndex
        repeat(last) { controller.onAction(KeyAction.FocusSegment(true)) }
        rule.waitForIdle()
        rule.onAllNodesWithContentDescription("文節 ${controller.uiState.segments[last].text}").onLast().assertIsDisplayed()
    }

    @Test fun `読み上げから、区切りを左右に動かせる`() {
        val controller = segments("きょうはあめ")
        val first = controller.readings()[0]
        rule.runOnIdle {
            boundary(controller, 0).fetchSemanticsNode().config[SemanticsActions.CustomActions].single { it.label == "左へ動かす" }.action()
        }
        assertEquals(first.dropLast(1), controller.readings()[0])
    }

    /** 読み上げは、ほかのものに隠れきった所を飛ばす */
    @Test fun `1文字の文節も、両どなりの区切りに隠れない`() {
        val texts = listOf("ここでは", "気", "物を", "脱ぐ")
        show(KeyboardUiState(isComposing = true, isConverting = true, segments = texts.map { SegmentItem(it, it) }, focusedSegment = 0))
        rule.waitForIdle()
        val chip = rule.onNodeWithContentDescription("文節 気").fetchSemanticsNode().touchBoundsInRoot
        val boundaries = rule.onAllNodesWithContentDescription("の区切り", substring = true).fetchSemanticsNodes().map { it.touchBoundsInRoot }
        val open = boundaries.filter { it.left > chip.left }.minOf { it.left } - boundaries.filter { it.left < chip.left }.maxOf { it.right }
        assertTrue("$chip $boundaries", open >= with(rule.density) { 16.dp.toPx() })
    }

    @Test fun `選んでいるものの背景が、どの配色でも地と見分けられる`() {
        val schemes = listOf(lightColorScheme(), darkColorScheme(), darkColorScheme().onBlack(), neutralColors(false), neutralColors(true), neutralColors(true).onBlack())
        fun contrast(a: Color, b: Color) = listOf(a, b).map { it.luminance() + 0.05f }.let { it.max() / it.min() }
        for (colors in schemes) {
            val (background, text) = colors.chosen()
            assertTrue("$background", contrast(background, colors.surfaceVariant) >= 1.3f)
            assertTrue("$background $text", contrast(background, text) >= 4.5f)
        }
    }

    @Test fun `改行キーは欄の動作の名前になり、未確定があれば確定になる`() {
        drive { startField(FieldPolicy.of(0x1, 3)) }
        tap("検索", "あ", "確定")
        assertEquals("あ", sink.text)
    }

    @Test fun `片手モードの帯で、左右の入れ替えと解除ができる`() {
        settings = TypingSettings(hand = Hand.RIGHT)
        drive()
        tap("左へ寄せる", "両手の幅に戻す")
        assertEquals(listOf(KeyAction.SetHand(Hand.LEFT), KeyAction.SetHand(Hand.BOTH)), actions)
    }

    @Test fun `フリックとみなす距離を変えられる`() {
        settings = TypingSettings(flickDp = 28)
        drive()
        flick("か", -22f, 0f)
        settings = TypingSettings(flickDp = 8)
        flick("か", -22f, 0f)
        assertEquals(listOf("か", "き"), actions.map { (it as KeyAction.Kana).text })
    }

    @Test fun `コピーした文の一覧から入れ、定型文にして、消す`() {
        drive { onCopied("会議は15時から"); onCopied("消す文") }
        tap("コピーした文と定型文")
        rule.onNodeWithText("会議は15時から").tap()
        assertEquals("会議は15時から", sink.text)
        rule.onAllNodesWithContentDescription("履歴から消す").onFirst().tap()
        rule.onNodeWithText("消す文").assertDoesNotExist()
        rule.onNodeWithContentDescription("定型文にする").tap()
        rule.onNodeWithContentDescription("定型文にする").assertDoesNotExist()
        rule.onNodeWithText("会議は15時から").assertExists()
        tap("文字に戻る")
        rule.onNodeWithContentDescription("あ").assertExists()
    }

    @Test fun `確定した直後だけ、道具の段に取り消しが出る`() {
        drive { "きょう".forEach { onAction(KeyAction.Kana(it.toString())) } }
        rule.onNodeWithContentDescription("確定を取り消す").assertDoesNotExist()
        tap("確定", "確定を取り消す", "確定", "改行")
        rule.onNodeWithContentDescription("確定を取り消す").assertDoesNotExist()
    }

    @Test fun `単語を追加し、編集し、削除する`() {
        var data by mutableStateOf(UserData())
        rule.setContent { DictionaryScreen(data, { data = it }, {}, {}, null, {}) }
        rule.onNodeWithText("単語を追加").performClick()
        rule.onNode(hasText("単語") and hasSetTextAction()).performTextInput("Kanae")
        rule.onNodeWithText("保存").assertIsNotEnabled()
        rule.onNodeWithText("よみ").performTextInput("叶え")
        rule.onNodeWithText("よみはひらがなで入力してください").assertExists()
        rule.onNodeWithText("保存").assertIsNotEnabled()
        rule.onNodeWithText("よみ").performTextReplacement("かなえ")
        rule.onNodeWithText("品詞: 名詞").performClick()
        rule.onNodeWithText("人名").performClick()
        rule.onNodeWithText("保存").performClick()
        assertEquals(listOf(UserWord("かなえ", "Kanae", "人名")), data.words)
        rule.onNodeWithText("Kanae").performClick()
        rule.onNodeWithText("よみ").performTextReplacement("かな")
        rule.onNodeWithText("保存").performClick()
        assertEquals(listOf(UserWord("かな", "Kanae", "人名")), data.words)
        rule.onNodeWithText("Kanae").performClick()
        rule.onNodeWithText("削除").performClick()
        assertEquals(UserData(), data)
    }

    /** 設定画面。選んだ値は [app] に入る */
    private var app by mutableStateOf(AppSettings())
    private fun settings(status: SettingsStatus = SettingsStatus(), actions: SettingsActions = SettingsActions()) =
        rule.setContent { SettingsScreen(app, { app = it }, status, actions) }

    @Test fun `設定はタブを替えて選び、段は1つずつ動く`() {
        settings()
        rule.onNodeWithText("フリックガイド").performScrollTo().performClick()
        assertTrue(app.typing.flickGuide)
        rule.onNodeWithContentDescription("キーの高さを上げる").performScrollTo().performClick()
        assertEquals(105, app.typing.heightPercent)
        repeat(2) { rule.onNodeWithContentDescription("フリック感度を上げる").performScrollTo().performClick() }
        assertEquals(TypingSettings.FLICK_RANGE.first, app.typing.flickDp)
        rule.onNodeWithContentDescription("フリック感度を上げる").assertIsNotEnabled()
        rule.onNodeWithText("変換").performClick()
        rule.onNodeWithText("大").performClick()
        rule.onNodeWithText("濁点・小文字の省略").performScrollTo().performClick()
        assertEquals(CandidateSize.LARGE to false, app.typing.candidateSize to app.omitMarks)
        rule.onNodeWithText("辞書").performClick()
        rule.onNodeWithText("24時間").performClick()
        assertEquals(24, app.clipHours)
    }

    @Test fun `キーボードの種類は言語ごとに選び、タブレットでは位置と分割も選べる`() {
        var tablet by mutableStateOf(false)
        rule.setContent { SettingsScreen(app, { app = it }, SettingsStatus(isTablet = tablet), SettingsActions()) }
        rule.onAllNodesWithText("QWERTY").onFirst().performClick()
        assertEquals(QwertyChoice(japanese = true), app.typing.qwerty)
        rule.onNodeWithText("QWERTYの分割").assertDoesNotExist()
        rule.onNodeWithText("片手モード").assertExists()
        tablet = true
        rule.onNodeWithText("片手モード").assertDoesNotExist()
        rule.onNodeWithText("12キーの位置").assertDoesNotExist()
        rule.onAllNodesWithText("12キー").onFirst().performClick()
        assertEquals(QwertyChoice(japanese = false, latin = true), app.typing.tabletQwerty)
        rule.onNodeWithText("右").performClick()
        rule.onNodeWithText("常に分割").performScrollTo().performClick()
        assertEquals(Hand.RIGHT to SplitMode.ALWAYS, app.typing.hand to app.typing.split)
        app = app.copy(typing = app.typing.copy(floating = true))
        rule.onAllNodesWithText("12キー").onFirst().performScrollTo().performClick()
        assertEquals(QwertyChoice(), app.typing.qwerty)
        assertEquals(QwertyChoice(japanese = false, latin = true), app.typing.tabletQwerty)
    }

    /** タブレットの画面。右の端がウィンドウの外に出る幅は、指で押せない */
    private fun tablet(widthDp: Int, landscape: Boolean, setup: KeyboardController.() -> Unit = {}): KeyboardController {
        val controller = KeyboardController(engine(), sink, NoDelay()).apply { setScreen(tablet = true, landscape = landscape); setup() }
        rule.setContent {
            MaterialTheme {
                Box(Modifier.requiredWidth(widthDp.dp)) {
                    KeyboardView(controller.uiState, { actions += it; controller.onAction(it); if (it is KeyAction.SetHand) settings = settings.copy(hand = it.hand) }, settings = settings)
                }
            }
        }
        return controller
    }

    private fun box(key: String) = rule.onAllNodesWithContentDescription(key).onFirst().getUnclippedBoundsInRoot()

    @Test fun `タブレットの数字キーは、かなの反対の端に並び、読みに続けて入る`() {
        tablet(1000, landscape = true) { onAction(KeyAction.ToggleQwerty) }
        val origin = box("1").left
        assertTrue("${box("あ").left}", box("あ").left - box("3").right > 48.dp)
        assertTrue("かなと同じ幅", abs((box("1").width - box("あ").width).value) < 1f)
        tap("3", "は", "確定")
        assertEquals("3は", sink.text)
        tap("右へ寄せる")
        assertEquals(origin, box("1").left)
        tap("中央へ戻す", "左へ寄せる")
        assertTrue(box("1").left > box("削除").right)
        tap("9")
        assertEquals(KeyAction.Kana("9"), actions.last())
        tap("数字に切り替え")
        rule.onAllNodesWithContentDescription("1").assertCountEquals(1)
    }

    @Test fun `横のタブレットは、道具の段でPCと同じ並びと分割を切り替える`() {
        tablet(1000, landscape = true)
        rule.onNodeWithContentDescription("Tab").assertDoesNotExist()
        tap("フル配列に切り替え", "Tab", "シフト固定", "A", "B", "シフト固定をオフ", "確定", "分割配列に切り替え")
        assertEquals("\tAB", sink.text)
        rule.onNodeWithContentDescription("Tab").assertDoesNotExist()
    }

    @Test fun `タブレットの12キーは、左右の空きから1段ずつ寄せる`() {
        tablet(1000, landscape = true)
        tap("12キーに切り替え", "あ", "確定")
        assertEquals("あ", sink.text)
        actions.clear()
        tap("右へ寄せる")
        rule.onNodeWithContentDescription("右へ寄せる").assertDoesNotExist()
        tap("中央へ戻す", "左へ寄せる", "中央へ戻す")
        assertEquals(listOf(Hand.RIGHT, Hand.BOTH, Hand.LEFT, Hand.BOTH), actions.map { (it as KeyAction.SetHand).hand })
        tap("QWERTYに切り替え")
        rule.onNodeWithContentDescription("q").assertExists()
    }

    @Test fun `打ちながら変えられる欄は、キーボードに効くタブだけに出る`() {
        settings()
        rule.onNodeWithText("入力テスト").assertExists()
        rule.onNode(hasSetTextAction()).assertIsFocused().performTextInput("あ")
        rule.onNodeWithText("外観").performClick()
        rule.onNode(hasSetTextAction()).assertTextContains("あ")
        rule.onNodeWithText("辞書").performClick()
        rule.onNode(hasSetTextAction()).assertDoesNotExist()
    }

    @Test fun `使い始める前は、次にすることだけを先頭に出す`() {
        var status by mutableStateOf(SettingsStatus(Readiness.DISABLED))
        var opened = 0
        rule.setContent { SettingsScreen(app, { app = it }, status, SettingsActions(getReady = { opened++ })) }
        rule.onNodeWithText("Kanaeを有効にする").performClick()
        assertEquals(1, opened)
        rule.onNode(hasSetTextAction()).assertDoesNotExist()
        status = SettingsStatus(Readiness.NOT_CHOSEN)
        rule.onNodeWithText("Kanaeに切り替える").performClick()
        assertEquals(2, opened)
        status = SettingsStatus()
        rule.onNodeWithText("Kanaeに切り替える").assertDoesNotExist()
    }

    @Test fun `学習データは、確かめてから削除する`() {
        var cleared = 0
        settings(actions = SettingsActions(clearLearning = { cleared++ }))
        rule.onNodeWithText("辞書").performClick()
        rule.onNodeWithText("学習データを削除").performClick()
        rule.onNodeWithText("キャンセル").performClick()
        assertEquals(0, cleared)
        rule.onNodeWithText("学習データを削除").performClick()
        rule.onNodeWithText("削除").performClick()
        assertEquals(1, cleared)
        rule.onNodeWithText("削除しました").assertExists()
    }

    /** 本物の状態機械から作った画面を画像にする。目で見て確かめるためのもの */
    private fun float(density: Float, screen: Pair<Int, Int>, onMoved: (FloatPlace) -> Unit = {}, onBounds: (Rect) -> Unit = {}, typography: Typography = Typography(), setup: KeyboardController.() -> Unit = {}): ImageComposeScene {
        val controller = KeyboardController(engine(), FakeSink(), NoDelay())
        controller.setScreen(tablet = true, landscape = true, floating = true)
        controller.setup()
        return ImageComposeScene((screen.first * density).toInt(), (screen.second * density).toInt(), Density(density)) {
            MaterialTheme(lightColorScheme(), typography = typography) {
                FloatingKeyboard(FloatPlace(0.5f, 1f), onMoved, onBounds) { KeyboardView(controller.uiState, controller::onAction, keyHeight = 48.dp) }
            }
        }
    }

    @Test fun `浮かせたキーボードをつまみで動かすと、場所と範囲が伝わる`() {
        var place: FloatPlace? = null
        var bounds = Rect.Zero
        val scene = float(1f, 1280 to 800, { place = it }, { bounds = it })
        scene.render()
        assertEquals(380f, bounds.width)
        assertEquals(800f, bounds.bottom)
        val from = Offset(bounds.center.x, bounds.bottom - 14)
        scene.sendPointerEvent(PointerEventType.Press, from)
        for (step in 1..10) scene.sendPointerEvent(PointerEventType.Move, from + Offset(-60f, -20f) * step.toFloat())
        scene.sendPointerEvent(PointerEventType.Release, from + Offset(-600f, -200f))
        scene.render(16_000_000)
        // 左の端より外へは出ない
        assertEquals(0f, place!!.x)
        assertEquals(0f, bounds.left)
        assertTrue("${bounds.bottom}", bounds.bottom in 590f..640f)
        scene.close()
    }

    @Test fun `画面の画像を書き出す`() {
        val out = File(System.getProperty("screenshots")).apply { mkdirs() }
        val fonts = File(System.getProperty("fonts"))
        val typography = kanaeTypography(
            FontFamily(
                Font(File(fonts, "ibm_plex_sans_jp_regular.ttf"), FontWeight.Normal),
                Font(File(fonts, "ibm_plex_sans_jp_medium.ttf"), FontWeight.Medium),
            ),
        )
        fun shot(name: String, w: Int, h: Int, dark: Boolean, live: Boolean = false, settings: TypingSettings = TypingSettings(), colors: ColorScheme? = null, above: Int = 0, setup: KeyboardController.() -> Unit) {
            val controller = KeyboardController(engine().apply { setLive(LiveSettings(enabled = live)) }, FakeSink(), NoDelay())
            controller.setup()
            val scene = ImageComposeScene(w * 2, (h + above) * 2, Density(2f)) {
                MaterialTheme(colors ?: if (dark) darkColorScheme() else lightColorScheme(), typography = typography) {
                    Box(Modifier.padding(top = above.dp)) {
                        KeyboardView(controller.uiState, {}, keyHeight = if (w >= 600) 54.dp else 52.dp, settings = settings, symbols = SYMBOLS)
                    }
                }
            }
            // 選んだ文節まで送る動きが終わるのを待つ
            (0..60).forEach { scene.render(it * 16_000_000L) }
            File(out, "$name.png").writeBytes(scene.render(1_000_000_000).encodeToData(EncodedImageFormat.PNG)!!.bytes)
            scene.close()
        }
        fun KeyboardController.kana(s: String) = s.forEach { onAction(KeyAction.Kana(it.toString())) }
        fun KeyboardController.type(s: String) = s.forEach { onAction(KeyAction.Character(it.toString())) }
        shot("phone-qwerty-words", 360, 272, dark = false) { onAction(KeyAction.ToggleLanguage); onAction(KeyAction.ToggleQwerty); type("recie") }
        shot("phone-qwerty-onishi", 360, 272, dark = true, settings = TypingSettings(letters = LetterLayout.BUILTIN[1])) { onAction(KeyAction.ToggleQwerty) }
        shot("phone-pinned", 360, 272, dark = false) { kana("きょう"); onAction(KeyAction.PinCandidate(1)) }
        shot("phone-flick", 360, 272, dark = false) { kana("きょう"); onAction(KeyAction.Space) }
        shot("phone-neutral", 360, 272, dark = false, colors = neutralColors(false)) { kana("きょう"); onAction(KeyAction.Space) }
        shot("phone-neutral-dark", 360, 272, dark = true, colors = neutralColors(true)) { kana("きょう"); onAction(KeyAction.Space) }
        shot("phone-black-square", 360, 324, dark = true, colors = neutralColors(true).onBlack(), settings = TypingSettings(radiusDp = 0)) { onAction(KeyAction.ToggleQwerty) }
        shot("phone-round", 360, 272, dark = true, settings = TypingSettings(radiusDp = 24)) {}
        shot("phone-segments", 360, 272, dark = false) { kana("ここではきものをぬぐ"); onAction(KeyAction.Space); onAction(KeyAction.FocusSegment(true)) }
        for (dark in listOf(false, true)) shot("phone-segments-drag${if (dark) "-dark" else ""}", 360, 272, dark, above = 80) { kana("ここではきものをぬぐ"); onAction(KeyAction.Space); onAction(KeyAction.PreviewBoundary(0, 3)) }
        val sentence = "あしたのごごにきょうとのかいぎしつでしりょうをくばる"
        shot("phone-segments-long", 360, 272, dark = true) { kana(sentence); onAction(KeyAction.Space); repeat(4) { onAction(KeyAction.FocusSegment(true)) }; onAction(KeyAction.JoinSegments(4)) }
        shot("phone-segments-black", 360, 272, dark = true, colors = neutralColors(true).onBlack()) { kana("ここではきものをぬぐ"); onAction(KeyAction.Space); onAction(KeyAction.FocusSegment(true)) }
        shot("phone-segments-opened", 360, 272, dark = false) { kana("ここではきものをぬぐ"); onAction(KeyAction.Space); onAction(KeyAction.OpenSegment(1)) }
        shot("phone-segments-held", 360, 272, dark = false) { kana("ここではきものをぬぐ"); onAction(KeyAction.Space); onAction(KeyAction.JoinSegments(1)) }
        shot("phone-typing", 360, 272, dark = false) { kana("ここではきものをぬぐ") }
        shot("phone-live-long", 360, 272, dark = false, live = true) { kana(sentence) }
        shot("phone-live", 360, 272, dark = false, live = true) { kana("きょうはいいてんきですね") }
        shot("phone-correction", 360, 272, dark = true) { kana("しゅみれーしょん") }
        shot("phone-flick-dark", 360, 272, dark = true) { kana("ぎっとはぶ") }
        shot("phone-flick-latin", 360, 272, dark = false) { onAction(KeyAction.ToggleLanguage) }
        shot("phone-qwerty-latin", 360, 324, dark = false) { onAction(KeyAction.ToggleLanguage); onAction(KeyAction.ToggleQwerty) }
        shot("phone-password", 360, 324, dark = false) { startField(FieldPolicy.of(0x81)) }
        val numbers = KeyAction.ShowPane(Pane.NUMBERS)
        val symbols = KeyAction.ShowPane(Pane.SYMBOLS)
        shot("phone-idle", 360, 272, dark = false) {}
        shot("phone-numbers", 360, 272, dark = false) { onAction(numbers) }
        shot("phone-number-field", 360, 272, dark = false) { startField(FieldPolicy.of(0x2, 5)) }
        shot("phone-phone-field", 360, 272, dark = true) { startField(FieldPolicy.of(0x3, 6)) }
        shot("phone-search", 360, 272, dark = false) { startField(FieldPolicy.of(0x1, 3)) }
        shot("phone-emoji", 360, 272, dark = false) { onAction(symbols) }
        shot("phone-recent", 360, 272, dark = true) { listOf("😀", "→", "(^^)", "👨‍👩‍👧", "🇯🇵").forEach { onAction(KeyAction.Symbol(it)) }; onAction(symbols) }
        shot("phone-one-hand", 360, 272, dark = false, settings = TypingSettings(hand = Hand.RIGHT)) { kana("きょう") }
        shot("phone-tall", 360, 336, dark = false, settings = TypingSettings(heightPercent = 130)) {}
        shot("phone-shift-lock", 360, 324, dark = false) { startField(FieldPolicy.of(0x81)); onAction(KeyAction.Shift); onAction(KeyAction.Shift) }
        val clips = KeyAction.ShowPane(Pane.CLIPS)
        shot("phone-clips-empty", 360, 272, dark = true) { onAction(clips) }
        shot("phone-clips", 360, 272, dark = false) {
            onCopied("東京都千代田区丸の内1丁目9番1号"); onCopied("打ち合わせは15時からに変わりました。\n場所は同じ会議室です。資料は前日までに送ってください。")
            onAction(KeyAction.KeepClip("お世話になっております。")); onAction(clips)
        }
        shot("phone-undo", 360, 272, dark = false) { kana("きょう"); onAction(KeyAction.Enter) }
        shot("phone-selection", 360, 272, dark = false) { onSelectionChanged(hasSelection = true) }
        fun page(name: String, tapAt: Offset? = null, content: @Composable () -> Unit) {
            val scene = ImageComposeScene(720, 1560, Density(2f)) {
                MaterialTheme(lightColorScheme(), typography = typography) {
                    Surface(Modifier.fillMaxSize()) { content() }
                }
            }
            scene.render()
            tapAt?.let {
                scene.sendPointerEvent(PointerEventType.Press, it * 2f); scene.sendPointerEvent(PointerEventType.Release, it * 2f)
                scene.render(500_000_000)
            }
            File(out, "$name.png").writeBytes(scene.render(1_000_000_000).encodeToData(EncodedImageFormat.PNG)!!.bytes)
            scene.close()
        }
        val words = UserData(listOf(UserWord("かなえ", "Kanae", "固有名詞"), UserWord("けんしゅう", "検収", "名詞サ変")), listOf(Phrase("お世話になっております。", "おせわ")))
        fun dictionary(data: UserData, initial: Entry? = null) = @Composable { DictionaryScreen(data, {}, {}, {}, null, {}, initial = initial) }
        page("dictionary", content = dictionary(words))
        page("dictionary-empty", content = dictionary(UserData()))
        val none = TableActions({}, {}, {})
        page("layouts") {
            LayoutScreen(TypingSettings(hardLetters = LetterLayout.BUILTIN[1]), {}, null, TableActions({}, {}, null), listOf(RomajiRule("la", "ら"), RomajiRule("wha", "")), none, null, {})
        }
        val broken = SettingsStatus(isKeyboardOpen = true, isZenzBroken = true, speed = KeyTimer.Summary(200, 12, 25), crashes = 2)
        page("settings-keys") { SettingsScreen(AppSettings(), {}, SettingsStatus(isKeyboardOpen = true), SettingsActions()) }
        page("settings-keys-tablet") {
            SettingsScreen(AppSettings(TypingSettings(tabletQwerty = QwertyChoice(latin = true))), {}, SettingsStatus(isKeyboardOpen = true, isTablet = true), SettingsActions())
        }
        page("settings-start") { SettingsScreen(AppSettings(), {}, SettingsStatus(Readiness.DISABLED), SettingsActions()) }
        for ((n, tab) in listOf("変換", "外観", "辞書", "その他").withIndex()) page("settings-${n + 2}", tapAt = Offset(72f * (n + 1) + 36, 24f)) {
            SettingsScreen(AppSettings(), {}, broken, SettingsActions())
        }
        page("dictionary-add", content = dictionary(words, Entry.Word(UserWord("けんしゅう", "検収", "名詞サ変"))))
        float(2f, 800 to 330, typography = typography) { kana("きょう"); onAction(KeyAction.Space) }.apply {
            render()
            File(out, "tablet-floating.png").writeBytes(render(16_000_000).encodeToData(EncodedImageFormat.PNG)!!.bytes)
            close()
        }
        shot("tablet-bar", 800, 64, dark = false) { setScreen(tablet = true, landscape = false); setHardware(true) }
        shot("tablet-bar-numbers", 800, 64, dark = false) {
            setScreen(tablet = true, landscape = false); setHardware(true); type("kyou"); repeat(3) { onHardKey(HardKey(HardCode.SPACE)) }
        }
        shot("tablet-split-numbers", 1280, 334, dark = false) { setScreen(tablet = true, landscape = true); onAction(KeyAction.SetCenter(SplitCenter.NUMBERS)) }
        shot("tablet-split-clips", 1280, 334, dark = true) {
            setScreen(tablet = true, landscape = true); onCopied("東京都千代田区丸の内1丁目9番1号"); onAction(KeyAction.KeepClip("お世話になっております。")); onAction(KeyAction.SetCenter(SplitCenter.CLIPS))
        }
        shot("tablet-emoji", 1280, 334, dark = false) { setScreen(tablet = true, landscape = true); onAction(symbols) }
        fun KeyboardController.tabletKeys(landscape: Boolean) { setScreen(tablet = true, landscape = landscape); onAction(KeyAction.ToggleQwerty) }
        shot("tablet-12keys", 1280, 264, dark = false) { tabletKeys(true); kana("きょう") }
        shot("tablet-12keys-right", 1280, 264, dark = true, settings = TypingSettings(hand = Hand.RIGHT)) { tabletKeys(true) }
        shot("tablet-12keys-portrait", 800, 264, dark = false) { tabletKeys(false) }
        shot("tablet-12keys-narrow", 600, 264, dark = false, settings = TypingSettings(hand = Hand.LEFT)) { tabletKeys(false) }
        shot("tablet-split", 1280, 334, dark = false) { setScreen(tablet = true, landscape = true); type("kyouha") }
        shot("tablet-wide", 1280, 350, dark = false) { setScreen(tablet = true, landscape = true); onAction(KeyAction.ToggleSplit) }
        shot("tablet-wide-english", 1280, 350, dark = true) { setScreen(tablet = true, landscape = true); onAction(KeyAction.ToggleSplit); onAction(KeyAction.ToggleLanguage); onAction(KeyAction.ShiftLock) }
        shot("tablet-wide-emoji", 1280, 350, dark = false) { setScreen(tablet = true, landscape = true); onAction(KeyAction.ToggleSplit); onAction(symbols) }
        shot("tablet-12keys-left", 1280, 264, dark = false, settings = TypingSettings(hand = Hand.LEFT)) { tabletKeys(true) }
        shot("tablet-full", 800, 334, dark = false) { setScreen(tablet = true, landscape = false); type("Kotlin") }
    }
}
