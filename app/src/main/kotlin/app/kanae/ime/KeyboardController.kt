package app.kanae.ime

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.kanae.bridge.EngineState
import app.kanae.bridge.InputEngine
import app.kanae.bridge.Language
import app.kanae.ui.KeyAction
import app.kanae.ui.KeyboardUiState
import app.kanae.ui.chooseLayout

/** スマートフォンで、12キーの代わりに QWERTY を使うか。言語ごとに覚える。 */
data class QwertyChoice(val japanese: Boolean = false, val latin: Boolean = false)

/** キー操作を変換エンジンと入力先へつなぐ。Android には依存しない。 */
class KeyboardController(
    private val engine: InputEngine,
    private val sink: TextSink,
    private var qwerty: QwertyChoice = QwertyChoice(),
    private val saveQwerty: (QwertyChoice) -> Unit = {},
) {
    var uiState by mutableStateOf(KeyboardUiState())
        private set

    private var current = EngineState()
    private var policy = FieldPolicy.DEFAULT
    private var japanese = true
    private var tablet = false
    private var landscape = false
    private var split: Boolean? = null

    fun setScreen(tablet: Boolean, landscape: Boolean) {
        this.tablet = tablet
        this.landscape = landscape
        render()
    }

    /** [restarting] は、入力先が同じ欄のまま入力をやり直したとき。選んでいた日本語・英字は保つ。 */
    fun startField(policy: FieldPolicy, restarting: Boolean = false) {
        current = engine.reset()
        if (!restarting || policy != this.policy) japanese = !policy.startsInLatin
        this.policy = policy
        render()
    }

    /** 欄から離れる。未確定の文字は入力先が確定済みとして残すので、こちらの状態だけ捨てる。 */
    fun finishField() {
        current = engine.reset()
        render()
    }

    /** 未確定の範囲の外へカーソルが動いた(入力先をタップしたなど) */
    fun onCursorLeftComposition() = finishField()

    fun onAction(action: KeyAction) {
        when (action) {
            is KeyAction.Kana -> if (policy.isDirect) sink.commit(action.text) else apply(engine.inputKana(action.text))
            is KeyAction.Character ->
                if (policy.isDirect || !japanese) sink.commit(action.text) else apply(engine.inputAscii(action.text))
            KeyAction.Modifier -> if (isComposing) apply(engine.toggleModifier())
            KeyAction.Backspace -> if (isComposing) apply(engine.backspace()) else sink.deleteBackward()
            KeyAction.Space -> onSpace()
            KeyAction.Enter -> if (isComposing) commit() else sink.performEnter()
            is KeyAction.ChooseCandidate -> apply(engine.commitCandidate(action.index))
            is KeyAction.MoveCursor -> { commit(); sink.moveCursor(action.direction) }
            KeyAction.ToggleLanguage -> if (!policy.isDirect) { commit(); japanese = !japanese; render() }
            KeyAction.ToggleSplit -> { split = !(split ?: landscape); render() }
            KeyAction.ToggleQwerty -> if (!policy.isDirect) { commit(); toggleQwerty(); render() }
        }
    }

    private val isComposing get() = current.composing.isNotEmpty()

    /** 英語と判定した語の後ろの空白は、変換ではなく単語の区切りとみなす。 */
    private fun onSpace() {
        when {
            !isComposing -> sink.commit(" ")
            current.language == Language.ENGLISH && current.selected == null -> sink.batch { commit(); sink.commit(" ") }
            else -> apply(engine.nextCandidate())
        }
    }

    private fun toggleQwerty() {
        qwerty = if (japanese) qwerty.copy(japanese = !qwerty.japanese) else qwerty.copy(latin = !qwerty.latin)
        saveQwerty(qwerty)
    }

    private fun commit() {
        if (isComposing) apply(engine.commit())
    }

    private fun apply(next: EngineState) {
        val before = current.composing
        current = next
        sink.batch {
            if (next.committed.isNotEmpty()) sink.commit(next.committed)
            if (next.composing != (if (next.committed.isEmpty()) before else "")) sink.setComposing(next.composing)
        }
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
            candidates = current.candidates,
            selected = current.selected,
        )
    }
}
