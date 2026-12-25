package app.kanae.ime

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.kanae.bridge.Converter
import app.kanae.bridge.EngineState
import app.kanae.bridge.InputEngine
import app.kanae.bridge.Language
import app.kanae.bridge.Phase
import app.kanae.bridge.Phrase
import app.kanae.ui.CandidateItem
import app.kanae.ui.ConversionStatus
import app.kanae.ui.KeyAction
import app.kanae.ui.KeyboardUiState
import app.kanae.ui.NUMBERED_CANDIDATES
import app.kanae.ui.Pane
import app.kanae.ui.Shift
import app.kanae.ui.chooseLayout
import app.kanae.ui.rememberSymbol

/** キー操作を変換エンジンと入力先へつなぐ。Android には依存しない。 */
class KeyboardController(
    private val engine: InputEngine,
    private val sink: TextSink,
    private val delay: Delay,
    private val memory: KeyboardMemory = KeyboardMemory.Volatile(),
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    /** 英字で、文頭などを自動で大文字にする */
    var autoCapitalize = true
    /** 外付けキーボードの Shift+空白で、日本語と英字を切り替える */
    var shiftSpace = false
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
    private var pane = Pane.LETTERS
    private var shift = Shift.OFF
    /** [shift] を、押されたのではなく文頭なので自動で入れた */
    private var shiftIsAuto = false
    private var shiftedAtMs = 0L
    private var hasSelection = false
    private var canFloat = false
    private var floating = false
    private var hardware = false
    /** 外付けキーボードをつないでいても、画面のキーを出す */
    private var keysWanted = false
    /** 外付けキーボードで候補を送り始めた。ここから数字で選べる */
    private var numbered = false
    private val clips = ClipHistory(nowMs)

    init { render() }

    /** 浮かせている間は幅が狭いので、タブレットでもスマートフォンの配列にする */
    fun setScreen(tablet: Boolean, landscape: Boolean, floating: Boolean = false) {
        this.tablet = tablet && !floating
        canFloat = tablet
        this.floating = tablet && floating
        this.landscape = landscape
        if (this.tablet && pane == Pane.NUMBERS) pane = Pane.LETTERS
        render()
    }

    /** 外付けキーボードがつながっていて、画面のキーは要らない */
    fun setHardware(hardware: Boolean) {
        if (this.hardware == hardware) return
        this.hardware = hardware
        keysWanted = false
        render()
    }

    /** 外付けキーボードのキーが押された */
    fun onHardKey(key: HardKey): HardKeyResult {
        val command = commandFor(
            key,
            HardKeyContext(
                isJapanese = japanese,
                isDirect = policy.isDirect,
                isComposing = isComposing,
                isConverting = isConverting,
                isNumbered = numbered,
                canUndoCommit = lastCommitted.isNotEmpty(),
                hasSelection = hasSelection,
                shiftSpace = shiftSpace,
            ),
        )
        val wasConverting = isConverting
        var result = HardKeyResult.HANDLED
        when (command) {
            is HardCommand.Press -> handle(command.action)
            HardCommand.Next -> apply(engine.nextCandidate())
            HardCommand.Previous -> if (isConverting) apply(engine.previousCandidate())
            is HardCommand.Pick -> {
                val index = numberedFrom() + command.number - 1
                if (index in current.candidates.indices) apply(engine.chooseCandidate(index))
            }
            is HardCommand.Rewrite -> apply(engine.transliterate(command.form))
            HardCommand.Cancel -> apply(engine.cancel())
            is HardCommand.UseLanguage -> useLanguage(command.japanese)
            HardCommand.CommitThenPass -> { commit(); forget(); result = HardKeyResult.RESEND }
            HardCommand.Pass -> {
                // 入力先が文を変えるので、直前の確定とのつながりは切れる
                if (!policy.isDirect && lastCommitted.isNotEmpty()) forget()
                result = HardKeyResult.PASS
            }
        }
        numbered = isConverting && when (command) {
            HardCommand.Next, HardCommand.Previous -> wasConverting
            else -> false
        }
        render()
        return result
    }

    private fun numberedFrom() = (current.selected ?: 0) / NUMBERED_CANDIDATES * NUMBERED_CANDIDATES

    /** [restarting] は、入力先が同じ欄のまま入力をやり直したとき。選んでいた日本語・英字は保つ。 */
    fun startField(policy: FieldPolicy, restarting: Boolean = false, hasSelection: Boolean = false) {
        forget()
        this.hasSelection = hasSelection
        engine.setPrivate(policy.isPrivate)
        if (!restarting || !policy.isSameField(this.policy)) {
            japanese = !policy.startsInLatin
            pane = if (policy.keypad != null && !tablet) Pane.NUMBERS else Pane.LETTERS
            shift = Shift.OFF
        }
        this.policy = policy
        updateCapital()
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

    /** 入力先のカーソルが動いた。自分が文字を入れたときも呼ばれる */
    fun onSelectionChanged(hasSelection: Boolean = false) {
        this.hasSelection = hasSelection
        updateCapital()
        render()
    }

    /** ほかのアプリで文がコピーされた。パスワードの印が付いたものは、呼ぶ側で除く */
    fun onCopied(text: String) {
        clips.add(text)
        render()
    }

    fun clearClips() {
        clips.clear()
        render()
    }

    /** 手で入れたシフトは変えない */
    private fun updateCapital() {
        if (shift != Shift.OFF && !shiftIsAuto) return
        shiftIsAuto = autoCapitalize && !japanese && !policy.isDirect && sink.wantsCapital()
        shift = if (shiftIsAuto) Shift.ONCE else Shift.OFF
    }

    /** 続けて2回押すと固定 */
    private fun pressShift() {
        val now = nowMs()
        shift = when {
            shift == Shift.ONCE && !shiftIsAuto && now - shiftedAtMs <= DOUBLE_TAP_MS -> Shift.LOCKED
            shift == Shift.OFF -> Shift.ONCE
            else -> Shift.OFF
        }
        shiftIsAuto = false
        shiftedAtMs = now
    }

    private fun releaseShift() {
        if (shift == Shift.ONCE) shift = Shift.OFF
    }

    fun onAction(action: KeyAction) {
        handle(action)
        render()
    }

    private fun handle(action: KeyAction) {
        when (action) {
            is KeyAction.Kana -> if (policy.isDirect) sink.commit(action.text) else apply(engine.inputKana(action.text))
            is KeyAction.Character -> {
                if (policy.isDirect || !japanese) outside { sink.commit(action.text) } else apply(engine.inputAscii(action.text))
                releaseShift()
            }
            is KeyAction.Literal -> insert(action.text)
            is KeyAction.Symbol -> {
                insert(action.text)
                if (!policy.isDirect && !policy.isPrivate) memory.recentSymbols = rememberSymbol(memory.recentSymbols, action.text)
            }
            KeyAction.Shift -> pressShift()
            is KeyAction.ShowPane -> pane = action.pane
            KeyAction.Modifier -> if (isComposing) apply(engine.toggleModifier())
            KeyAction.Backspace -> if (isComposing) apply(engine.backspace()) else deleteCommitted()
            KeyAction.DeleteWord -> if (isComposing) discard() else deleteWord()
            KeyAction.Space -> onSpace()
            KeyAction.Enter -> if (isComposing) commit() else outside { sink.performEnter() }
            is KeyAction.ChooseCandidate -> apply(engine.chooseCandidate(action.index))
            is KeyAction.MoveCursor -> { commit(); outside { sink.moveCursor(action.direction) } }
            is KeyAction.FocusSegment -> if (isConverting) apply(engine.focusSegment(action.forward))
            is KeyAction.ResizeSegment -> if (isConverting) apply(engine.resizeSegment(action.longer))
            KeyAction.ToggleLanguage -> useLanguage(!japanese)
            KeyAction.ToggleSplit -> split = !(split ?: landscape)
            KeyAction.ToggleQwerty -> if (!policy.isDirect) { commit(); toggleQwerty(); pane = Pane.LETTERS }
            KeyAction.UndoCommit -> undoCommit()
            KeyAction.Reconvert -> reconvert()
            is KeyAction.KeepClip -> {
                if (memory.phrases.none { it.text == action.text }) memory.phrases = listOf(Phrase(action.text)) + memory.phrases
                clips.remove(action.text)
            }
            is KeyAction.ForgetClip -> clips.remove(action.text)
            KeyAction.ToggleKeys -> keysWanted = !keysWanted
            is KeyAction.SetCenter -> memory.splitCenter = action.center
            // キーボードの外のこと。サービスが受け持つ
            is KeyAction.SetHand, KeyAction.ToggleFloating, KeyAction.OpenSettings, KeyAction.OpenDictionary, KeyAction.RegisterWord -> Unit
        }
    }

    private fun useLanguage(japanese: Boolean) {
        if (policy.isDirect || this.japanese == japanese) return
        commit()
        this.japanese = japanese
        pane = Pane.LETTERS
        shift = Shift.OFF
        updateCapital()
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
    private fun deleteCommitted(delete: () -> Unit = sink::deleteBackward) {
        if (lastCommitted.isNotEmpty() && sink.endsWith(lastCommitted)) engine.undoLearning()
        outside(delete)
    }

    private fun deleteWord() {
        val length = lastWordLength(sink.textBefore(WORD_SCAN).orEmpty())
        if (length == 0) deleteCommitted() else deleteCommitted { sink.deleteBefore(length) }
    }

    /** 未確定の文字を、確定せずに全部消す */
    private fun discard() {
        sink.setComposing("")
        forget()
    }

    /** 確定した文字を消し、確定する前の、候補を選んでいた状態に戻す */
    private fun undoCommit() {
        val committed = lastCommitted
        // 入力先が書き換えていたら、消す場所を間違えるので何もしない
        if (committed.isEmpty() || !sink.endsWith(committed)) return forget()
        val restored = engine.undoCommit() ?: return forget()
        sink.batch {
            sink.deleteBefore(committed.length)
            apply(restored)
        }
    }

    /** 選んでいる範囲を、変換中の状態に戻す */
    private fun reconvert() {
        if (isComposing || policy.isDirect) return
        forget()
        val text = sink.selectedText()
        if (text.isNotEmpty()) engine.reconvert(text)?.let(::apply)
    }

    private fun insert(text: String) = sink.batch {
        commit()
        outside { sink.commit(text) }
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
        val now = memory.qwerty
        memory.qwerty = if (japanese) now.copy(japanese = !now.japanese) else now.copy(latin = !now.latin)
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
        next.liveAfterMs?.takeUnless { policy.isReading }?.let { ms -> delay.start(ms) { apply(engine.convertLive()) } }
        render()
    }

    private fun render() {
        // 12キーでは打てない記号があるので、パスワード欄などは必ず QWERTY にする
        val useQwerty = policy.isDirect || memory.qwerty.let { if (japanese) it.japanese else it.latin }
        uiState = KeyboardUiState(
            layout = chooseLayout(tablet, landscape, japanese, split, useQwerty),
            isTablet = tablet,
            isJapanese = japanese,
            isDirectInput = policy.isDirect,
            pane = pane,
            keypad = policy.keypad,
            shift = shift,
            enter = policy.enter,
            isComposing = isComposing,
            isConverting = isConverting,
            candidates = current.candidates.map { CandidateItem(it.text, it.isCorrection) },
            selected = current.selected,
            reading = current.reading,
            status = status(),
            recentSymbols = memory.recentSymbols,
            canUndoCommit = lastCommitted.isNotEmpty(),
            hasSelection = hasSelection && !policy.isDirect && !isComposing,
            clips = if (policy.isDirect) emptyList() else clips.texts,
            phrases = if (policy.isDirect) emptyList() else memory.phrases.map { it.text },
            center = memory.splitCenter,
            canFloat = canFloat,
            isFloating = floating,
            hasHardware = hardware,
            isBarOnly = hardware && !keysWanted,
            numberedFrom = if (numbered) numberedFrom() else null,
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

    private companion object {
        const val DOUBLE_TAP_MS = 350L
        /** 1つの単語を探すのに読む長さ */
        const val WORD_SCAN = 64
    }
}
