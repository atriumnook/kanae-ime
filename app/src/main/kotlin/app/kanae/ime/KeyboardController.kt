package app.kanae.ime

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.kanae.bridge.Converter
import app.kanae.bridge.EngineState
import app.kanae.bridge.InputEngine
import app.kanae.bridge.Language
import app.kanae.bridge.Phase
import app.kanae.ui.CandidateItem
import app.kanae.ui.ConversionStatus
import app.kanae.ui.KeyAction
import app.kanae.ui.KeyboardUiState
import app.kanae.ui.chooseLayout

/** スマートフォンで、12キーの代わりに QWERTY を使うか。言語ごとに覚える。 */
data class QwertyChoice(val japanese: Boolean = false, val latin: Boolean = false)

/** キー操作を変換エンジンと入力先へつなぐ。Android には依存しない。 */
class KeyboardController(
    private val engine: InputEngine,
    private val sink: TextSink,
    private val delay: Delay,
    private var qwerty: QwertyChoice = QwertyChoice(),
    private val saveQwerty: (QwertyChoice) -> Unit = {},
) {
    var uiState by mutableStateOf(KeyboardUiState())
        private set

    private var current = EngineState()
    /** 直前の操作で確定した文字。別の操作をしたら空に戻す */
    private var lastCommitted = ""
    private var policy = FieldPolicy.DEFAULT
    private var japanese = true
    private var tablet = false
    private var landscape = false
    private var split: Boolean? = null

    init { render() }

    fun setScreen(tablet: Boolean, landscape: Boolean) {
        this.tablet = tablet
        this.landscape = landscape
        render()
    }

    /** [restarting] は、入力先が同じ欄のまま入力をやり直したとき。選んでいた日本語・英字は保つ。 */
    fun startField(policy: FieldPolicy, restarting: Boolean = false) {
        forget()
        engine.setPrivate(policy.isPrivate)
        if (!restarting || policy != this.policy) japanese = !policy.startsInLatin
        this.policy = policy
        render()
    }

    /** 欄から離れる。未確定の文字は入力先が確定済みとして残すので、こちらの状態だけ捨てる。 */
    fun finishField() {
        forget()
        engine.save()
        render()
    }

    /** 未確定の範囲の外へカーソルが動いた(入力先をタップしたなど) */
    fun onCursorLeftComposition() {
        forget()
        render()
    }

    fun onAction(action: KeyAction) {
        when (action) {
            is KeyAction.Kana -> if (policy.isDirect) sink.commit(action.text) else apply(engine.inputKana(action.text))
            is KeyAction.Character ->
                if (policy.isDirect || !japanese) outside { sink.commit(action.text) } else apply(engine.inputAscii(action.text))
            KeyAction.Modifier -> if (isComposing) apply(engine.toggleModifier())
            KeyAction.Backspace -> if (isComposing) apply(engine.backspace()) else deleteCommitted()
            KeyAction.Space -> onSpace()
            KeyAction.Enter -> if (isComposing) commit() else outside { sink.performEnter() }
            is KeyAction.ChooseCandidate -> apply(engine.chooseCandidate(action.index))
            is KeyAction.MoveCursor -> { commit(); outside { sink.moveCursor(action.direction) } }
            is KeyAction.FocusSegment -> if (isConverting) apply(engine.focusSegment(action.forward))
            is KeyAction.ResizeSegment -> if (isConverting) apply(engine.resizeSegment(action.longer))
            KeyAction.ToggleLanguage -> if (!policy.isDirect) { commit(); japanese = !japanese; render() }
            KeyAction.ToggleSplit -> { split = !(split ?: landscape); render() }
            KeyAction.ToggleQwerty -> if (!policy.isDirect) { commit(); toggleQwerty(); render() }
        }
    }

    private val isComposing get() = current.composing.isNotEmpty()
    private val isConverting get() = current.phase == Phase.CONVERTING

    /** 英語と判定した語の後ろの空白は、変換ではなく単語の区切りとみなす。 */
    private fun onSpace() {
        when {
            !isComposing -> outside { sink.commit(" ") }
            current.language == Language.ENGLISH && !isConverting -> sink.batch { commit(); outside { sink.commit(" ") } }
            else -> apply(engine.nextCandidate())
        }
    }

    /** 確定した直後に消すのは変換の間違いを直すためなので、その確定で学習したことも取り消す。 */
    private fun deleteCommitted() {
        if (lastCommitted.isNotEmpty() && sink.endsWith(lastCommitted)) engine.undoLearning()
        outside { sink.deleteBackward() }
    }

    /** 変換エンジンを通さずに文を変える。確定した語との前後関係が切れるので、エンジンにも忘れさせる。 */
    private fun outside(change: () -> Unit) {
        change()
        if (!policy.isDirect) forget()
    }

    private fun forget() {
        delay.cancel()
        lastCommitted = ""
        current = engine.reset()
    }

    private fun toggleQwerty() {
        qwerty = if (japanese) qwerty.copy(japanese = !qwerty.japanese) else qwerty.copy(latin = !qwerty.latin)
        saveQwerty(qwerty)
    }

    private fun commit() {
        if (isComposing) apply(engine.commit())
    }

    private fun apply(next: EngineState) {
        delay.cancel()
        val before = current
        current = next
        lastCommitted = if (isComposing) "" else next.committed
        sink.batch {
            if (next.committed.isNotEmpty()) sink.commit(next.committed)
            val shown = if (next.committed.isEmpty()) before.composing to before.focus else "" to null
            if (next.composing to next.focus != shown) sink.setComposing(next.composing, next.focus)
        }
        next.liveAfterMs?.let { ms -> delay.start(ms) { apply(engine.convertLive()) } }
        render()
    }

    private fun render() {
        // 12キーでは打てない記号があるので、パスワード欄などは必ず QWERTY にする
        val useQwerty = policy.isDirect || (if (japanese) qwerty.japanese else qwerty.latin)
        uiState = KeyboardUiState(
            layout = chooseLayout(tablet, landscape, japanese, split, useQwerty),
            isTablet = tablet,
            isJapanese = japanese,
            isDirectInput = policy.isDirect,
            isComposing = isComposing,
            isConverting = isConverting,
            candidates = current.candidates.map { CandidateItem(it.text, it.isCorrection) },
            selected = current.selected,
            reading = current.reading,
            status = status(),
        )
    }

    /** Mozc を読めていないことは、打っていない間も知らせる。 */
    private fun status() = when {
        policy.isDirect -> null
        engine.converter == Converter.BUILTIN -> ConversionStatus.BUILTIN
        !isComposing -> null
        current.phase == Phase.TYPING -> ConversionStatus.TYPING
        else -> ConversionStatus.MOZC
    }
}
