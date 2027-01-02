package app.kanae.ime

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.kanae.bridge.Converter
import app.kanae.bridge.Candidate
import app.kanae.bridge.EngineState
import app.kanae.bridge.Form
import app.kanae.bridge.InputEngine
import app.kanae.bridge.Language
import app.kanae.bridge.Phase
import app.kanae.bridge.Phrase
import app.kanae.bridge.Segment
import app.kanae.ui.BoundaryPreview
import app.kanae.ui.CandidateItem
import app.kanae.ui.ConversionStatus
import app.kanae.ui.Direction
import app.kanae.ui.KeyAction
import app.kanae.ui.KeyboardUiState
import app.kanae.ui.NUMBERED_CANDIDATES
import app.kanae.ui.Pane
import app.kanae.ui.SegmentItem
import app.kanae.ui.Shift
import app.kanae.ui.chooseLayout
import app.kanae.ui.rememberSymbol

/** キー操作を変換エンジンと入力先へつなぐ。Android には依存しない。 */
class KeyboardController(
    private val engine: InputEngine,
    private val sink: TextSink,
    private val delay: Delay,
    private val memory: KeyboardMemory = KeyboardMemory.Volatile(),
    private val corrector: Corrector = Corrector.None,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private val clips = ClipHistory(nowMs)
    /** 英字で、文頭などを自動で大文字にする */
    var autoCapitalize = true
    /** 外付けキーボードの Shift+空白で、日本語と英字を切り替える */
    var shiftSpace = false
    /** 英字を打っている間に、単語の候補を出す */
    var suggestsWords = true
    /** コピーした文を覚えておく時間 */
    var clipHours by clips::keepHours
    var uiState by mutableStateOf(KeyboardUiState())
        private set

    private var current = EngineState()
    /** 文脈に合う表記を選び直している */
    private var refining = false
    /** 画面の確定キーで確定した時刻 */
    private var enteredAtMs: Long? = null
    private var field = 0
    /** 直前の操作で確定した文字。別の操作をしたら空に戻す */
    private var lastCommitted = ""
    private var policy = FieldPolicy.DEFAULT
    private var japanese = true
    private var tablet = false
    /** ふだんは12キーで、英字の間だけ地球儀で QWERTY にしている */
    private var full = false
    private var landscape = false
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
    /** 英字で打っている途中の単語と、その候補 */
    private var word = ""
    private var suggestions = emptyList<Candidate>()
    /** 英単語の候補を選んで、後ろに空白を足した。続けて句読点を打ったら、その空白は消す */
    private var spacedByChoice = false
    /** 1文字ずつ開いている文節 */
    private var opened: Int? = null
    /** 区切りを引いている間に見せるもの */
    private var preview: BoundaryPreview? = null

    init { render() }

    /** 浮かせている間は幅が狭いので、タブレットでもスマートフォンの配列にする */
    fun setScreen(tablet: Boolean, landscape: Boolean, floating: Boolean = false) {
        this.tablet = tablet && !floating
        canFloat = tablet
        this.floating = tablet && floating
        this.landscape = landscape
        leaveNumbers()
        render()
    }

    /** 設定画面でキーボードの種類が変わったときに、開いたままのキーボードへ効かせる */
    fun refreshLayout() {
        if (layout() == uiState.layout && qwerty == uiState.usesQwerty) return
        commit()
        leaveNumbers()
        render()
    }

    /** ふだんの配列が QWERTY か */
    private var qwerty: Boolean
        get() = if (tablet) memory.tabletQwerty else memory.qwerty
        set(value) { if (tablet) memory.tabletQwerty = value else memory.qwerty = value }

    private fun layout() = chooseLayout(tablet, landscape, japanese, memory.split, showsQwerty)

    private val showsQwerty get() = qwerty || full

    /** 数字の欄でテンキーを出すか。タブレットの QWERTY には数字の段があるので、ふだん12キーを使うときだけ */
    private val usesKeypad get() = policy.keypad != null && (!tablet || !qwerty)

    /** タブレットには数字のキーがいつもあるので、数字の画面はテンキーにだけ使う */
    private fun leaveNumbers() {
        if (tablet && pane == Pane.NUMBERS && !usesKeypad) pane = Pane.LETTERS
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
        leaveSegments()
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
                forgetWord()
                if (!policy.isDirect) sink.finishComposing()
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
        forgetWord()
        this.hasSelection = hasSelection
        engine.setPrivate(policy.isPrivate)
        val isNew = !restarting || !policy.isSameField(this.policy)
        if (isNew) {
            field++ // 試験なし: 前と違えばよい番号なので、増やしても減らしても同じ
            japanese = !policy.startsInLatin
            full = false
            shift = Shift.OFF
        }
        this.policy = policy
        if (isNew) pane = if (usesKeypad) Pane.NUMBERS else Pane.LETTERS
        updateCapital()
        render()
    }

    /** 欄から離れる。未確定の文字は入力先が確定済みとして残すので、こちらの状態だけ捨てる。 */
    fun finishField() {
        forget()
        forgetWord()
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
        // 削除は、入力先に伝わるまで少し遅れる。そのあとの単語で候補を出し直す
        if (word.isNotEmpty() && (hasSelection || word != wordBefore())) suggest()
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
        val now = nowMs()
        val entered = enteredAtMs
        enteredAtMs = null
        if (action == KeyAction.Enter) {
            // 確定キーを勢いで2回押したときに、改行や送信をしない
            if (!isComposing && entered != null && now - entered < ENTER_GUARD_MS) return
            if (isComposing) enteredAtMs = now
        }
        handle(action)
        if (isComposing) enteredAtMs = null
        render()
    }

    private fun handle(action: KeyAction) {
        val wasSpaced = spacedByChoice
        spacedByChoice = false
        val wasOpened = opened != null
        leaveSegments()
        when (action) {
            is KeyAction.Kana -> if (policy.isDirect) sink.commit(action.text) else apply(engine.inputKana(action.text))
            is KeyAction.Character -> {
                when {
                    !policy.isDirect && japanese -> apply(engine.inputAscii(action.text))
                    wasSpaced && action.text in CLOSING && sink.endsWith(" ") -> sink.batch {
                        sink.deleteBefore(1)
                        outside { sink.commit(action.text) }
                    }
                    else -> sink.batch { commit(); outside { sink.commit(action.text) } }
                }
                releaseShift()
            }
            is KeyAction.Literal -> insert(action.text)
            is KeyAction.Symbol -> {
                insert(action.text)
                if (!policy.isDirect && !policy.isPrivate) memory.recentSymbols = rememberSymbol(memory.recentSymbols, action.text)
            }
            KeyAction.Shift -> pressShift()
            KeyAction.ShiftLock -> {
                shift = if (shift == Shift.LOCKED) Shift.OFF else Shift.LOCKED
                shiftIsAuto = false
            }
            // 外付けキーボードの Tab と同じ
            KeyAction.Tab -> if (isComposing) apply(engine.nextCandidate()) else outside { sink.pressTab() }
            is KeyAction.ShowPane -> {
                // 記号や履歴の一覧は、打ちかけの文字があると出ない
                if (action.pane == Pane.SYMBOLS || action.pane == Pane.CLIPS) commit()
                pane = action.pane
            }
            KeyAction.NextKind -> when {
                policy.isDirect -> pane = if (pane == Pane.NUMBERS) Pane.LETTERS else Pane.NUMBERS
                pane == Pane.NUMBERS -> { pane = Pane.LETTERS; useLanguage(true) }
                // 英字を通り過ぎて数字へ進んでも読みを続けられるよう、英字を打つまでは確定しない
                japanese -> useLanguage(false, keepsReading = true)
                // 「12」のあとに「がつ」と続けて変換できるよう、数字は日本語の読みに入れる
                else -> { useLanguage(true, keepsReading = true); if (!tablet) pane = Pane.NUMBERS }
            }
            KeyAction.Modifier -> if (isComposing) apply(engine.toggleModifier())
            KeyAction.Backspace -> if (wasOpened) Unit else if (isComposing) apply(engine.backspace()) else deleteCommitted()
            KeyAction.DeleteWord -> if (isComposing) discard() else deleteWord()
            KeyAction.Space -> onSpace()
            KeyAction.PreviousCandidate -> if (isConverting) apply(engine.previousCandidate())
            KeyAction.Katakana -> if (isComposing) apply(engine.transliterate(Form.KATAKANA))
            KeyAction.BackToReading -> if (isConverting) apply(engine.cancel())
            // カーソルが読みの途中にある間は、変換する前なので、先に変換して見せる
            KeyAction.Enter -> if (current.caret != null) apply(engine.nextCandidate()) else if (isComposing) commit() else outside { sink.performEnter() }
            is KeyAction.ChooseCandidate -> if (suggestions.isEmpty()) apply(engine.chooseCandidate(action.index)) else chooseWord(action.index)
            is KeyAction.PinCandidate -> engine.pinOf(action.index)?.let { pin ->
                memory.pins = if (pin in memory.pins) memory.pins - pin else listOf(pin) + memory.pins
                apply(engine.setPins(memory.pins))
            }
            is KeyAction.ForgetCandidate -> apply(engine.forgetCandidate(action.index))
            is KeyAction.Retype -> retype(action.next)
            is KeyAction.MoveCursor -> moveCursor(action)
            is KeyAction.FocusSegment -> if (isConverting) apply(engine.focusSegment(action.forward))
            is KeyAction.ResizeSegment -> if (isConverting) apply(engine.resizeSegment(action.longer))
            is KeyAction.FocusSegmentAt -> apply(engine.focusSegmentAt(action.index))
            is KeyAction.JoinSegments -> apply(engine.joinSegments(action.index))
            is KeyAction.PreviewBoundary -> {
                val shown = engine.previewBoundary(action.index, action.size).map { it.toItem() }
                preview = if (shown.size == 2) BoundaryPreview(action.index, shown[0], shown[1]) else null
            }
            is KeyAction.MoveBoundary -> apply(engine.moveBoundary(action.index, action.size))
            is KeyAction.OpenSegment -> { apply(engine.focusSegmentAt(action.index)); opened = action.index }
            is KeyAction.SplitSegment -> apply(engine.splitSegment(action.index, action.at))
            KeyAction.UndoSegments -> apply(engine.undoSegments())
            KeyAction.KeepBoundary, KeyAction.CloseSegment -> Unit
            KeyAction.ToggleLanguage -> if (!policy.isDirect) useLanguage(!japanese)
            KeyAction.SwitchKeyboard -> when {
                !showsQwerty -> { commit(); useLanguage(false, keepsReading = true); full = true; pane = Pane.LETTERS }
                policy.isDirect -> full = false
                else -> useLanguage(!japanese)
            }
            KeyAction.ToggleSplit -> memory.split = memory.split.toggled(landscape)
            KeyAction.ToggleQwerty -> { commit(); qwerty = !showsQwerty; full = false; pane = Pane.LETTERS }
            KeyAction.UndoCommit -> if (!isComposing) undoCommit()
            KeyAction.Reconvert -> reconvert()
            is KeyAction.KeepClip -> {
                if (memory.phrases.none { it.text == action.text }) memory.phrases = listOf(Phrase(action.text)) + memory.phrases
                clips.remove(action.text)
            }
            is KeyAction.ForgetClip -> clips.remove(action.text)
            KeyAction.ToggleKeys -> keysWanted = !keysWanted
            is KeyAction.SetCenter -> memory.splitCenter = action.center
            // キーボードの外のことは、サービスが受け持つ
            // 試験なし: 何もしない分岐なので、どちらへ進んでも同じ
            is KeyAction.SetHand, KeyAction.ToggleHold, is KeyAction.SetTools, KeyAction.ToggleFloating,
            KeyAction.OpenSettings, KeyAction.OpenTheme, KeyAction.OpenDictionary, KeyAction.RegisterWord -> Unit // 試験なし: 上と同じ
        }
        when (action) {
            is KeyAction.Character, KeyAction.Backspace -> suggest()
            is KeyAction.Retype -> Unit
            else -> forgetWord()
        }
    }

    /** 打ちかけの読みがあれば、その中を動く。変換中と、英語と判定した綴りは、確定してから入力先の中を動く */
    private fun moveCursor(action: KeyAction.MoveCursor) {
        if (isComposing && !isConverting && current.language != Language.ENGLISH) {
            when (action.direction) {
                Direction.LEFT -> apply(engine.moveCaret(-1))
                Direction.RIGHT -> apply(engine.moveCaret(1))
                Direction.UP, Direction.DOWN -> Unit
            }
        } else {
            commit()
            outside { sink.moveCursor(action.direction, action.staysInField) }
        }
    }

    private fun leaveSegments() {
        opened = null
        preview = null
    }

    /** ケータイ打ちで、直前の1文字を替える。大文字で打った字は、大文字のまま替える */
    private fun retype(next: KeyAction) {
        val old = if (isComposing) current.composing.take(current.caret ?: Int.MAX_VALUE).lastOrNull() else sink.textBefore(1)?.lastOrNull()
        val isUpper = old?.isUpperCase() == true
        sink.batch {
            if (isComposing) apply(engine.backspace()) else outside { sink.deleteBefore(1) }
            handle(if (next is KeyAction.Character && isUpper) KeyAction.Character(next.text.uppercase()) else next)
        }
    }

    private fun suggest() {
        forgetWord()
        if (!suggestsWords || japanese || !policy.suggestsWords || hasSelection) return
        // 単語の途中では、後ろに続く字と合わない候補になる
        val typed = wordBefore()
        if (typed.isEmpty() || sink.charAfter()?.let(::isInWord) == true) return
        word = typed
        suggestions = engine.suggestEnglish(typed)
    }

    private fun forgetWord() {
        word = ""
        suggestions = emptyList()
    }

    private fun wordBefore() = sink.textBefore(WORD_SCAN).orEmpty().takeLastWhile(::isInWord)

    /** 打ちかけの単語を候補に替える。続けて次の単語を打てるよう、空白を足す */
    private fun chooseWord(index: Int) {
        val chosen = suggestions.getOrNull(index) ?: return
        if (!sink.endsWith(word)) return
        sink.batch {
            sink.deleteBefore(word.length)
            outside { sink.commit(chosen.text + " ") }
        }
        releaseShift()
        spacedByChoice = true
    }

    private fun useLanguage(japanese: Boolean, keepsReading: Boolean = false) {
        if (policy.isDirect || this.japanese == japanese) return
        if (!keepsReading) commit()
        this.japanese = japanese
        full = false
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
        if (!policy.isDirect) sink.finishComposing()
        change()
        if (!policy.isDirect) forget()
    }

    private fun forget() {
        stopWaiting()
        leaveSegments()
        lastCommitted = ""
        current = engine.reset()
    }

    private fun commit() {
        if (isComposing) apply(engine.commit())
    }

    private fun apply(next: EngineState) {
        stopWaiting()
        val before = current
        current = next
        lastCommitted = if (isComposing) "" else next.committed
        sink.batch {
            if (before.composing.isEmpty()) sink.finishComposing()
            if (next.committed.isNotEmpty()) sink.commit(next.committed)
            val shown = if (next.committed.isEmpty()) Triple(before.composing, before.focus, before.caret) else Triple("", null, null)
            if (Triple(next.composing, next.focus, next.caret) != shown) sink.setComposing(next.composing, next.focus, next.caret)
        }
        next.liveAfterMs?.takeUnless { policy.isReading }?.let { ms -> delay.start(ms) { apply(engine.convertLive()) } }
        refine()
        render()
    }

    private fun stopWaiting() {
        delay.cancel()
        corrector.cancel()
        refining = false
    }

    /** いま見せている変換を、前の文に合わせて直す。打つのは待たせない */
    private fun refine() {
        val draft = engine.draft() ?: return
        // 候補を選んでいる間に遅れて並びが変わると、違うものを選ばせてしまう
        val limit = if (isConverting) CONVERTING_LIMIT_MS else LIVE_LIMIT_MS
        refining = corrector.start(draft, limit, ::context) { surfaces ->
            refining = false
            engine.apply(draft, surfaces)?.let(::apply) ?: render()
        }
    }

    /** 未確定の文字の前にある文。わからなければ空 */
    private fun context(): String {
        val composing = current.composing
        val before = sink.textBefore(CONTEXT_CHARS + composing.length).orEmpty()
        return if (before.endsWith(composing)) before.dropLast(composing.length) else ""
    }

    private fun render() {
        uiState = KeyboardUiState(
            layout = layout(),
            isTablet = tablet,
            isJapanese = japanese,
            isDirectInput = policy.isDirect,
            isNumberField = policy.keypad != null,
            usesQwerty = qwerty,
            pane = pane,
            keypad = policy.keypad.takeIf { usesKeypad },
            shift = shift,
            isAutoShift = shift == Shift.ONCE && shiftIsAuto,
            enter = policy.enter,
            isComposing = isComposing,
            isConverting = isConverting,
            candidates = if (suggestions.isNotEmpty()) suggestions.map { CandidateItem(it.text, it.isCorrection) } else current.candidates.map {
                CandidateItem(it.text, it.isCorrection, it.isPinned, canPin = !it.isPhrase && !policy.isPrivate, canForget = it.isLearned)
            },
            selected = current.selected,
            segments = current.segments.map { it.toItem() },
            focusedSegment = focusedSegment(),
            openedSegment = opened,
            preview = preview,
            canUndoSegments = current.canUndoSegments,
            reading = current.reading.ifEmpty { current.composing },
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
            field = field,
        )
    }

    private fun focusedSegment(): Int? {
        val start = current.focus?.first ?: return null
        val starts = current.segments.runningFold(0) { at, segment -> at + segment.text.length }
        return starts.indexOf(start).takeIf { it in current.segments.indices }
    }

    private fun Segment.toItem() = SegmentItem(reading, text)

    /** Mozc を読めていないことは、打っていない間も知らせる。 */
    private fun status() = when {
        policy.isDirect -> null
        engine.converter == Converter.BUILTIN -> ConversionStatus.BUILTIN
        !isComposing -> null
        refining -> ConversionStatus.REFINING
        current.phase == Phase.TYPING -> ConversionStatus.TYPING
        current.isRefined -> ConversionStatus.REFINED
        else -> ConversionStatus.MOZC
    }

    internal companion object {
        private const val DOUBLE_TAP_MS = 350L
        private const val ENTER_GUARD_MS = 300L
        /** 1つの単語を探すのに読む長さ */
        private const val WORD_SCAN = 64
        /** モデルが一度に読む文脈の長さ */
        private const val CONTEXT_CHARS = 40
        private const val LIVE_LIMIT_MS = 1500
        const val CONVERTING_LIMIT_MS = 300
        /** 前に空白を置かない記号 */
        private const val CLOSING = ".,?!:;)]}'\""

        private fun isInWord(c: Char) = c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '\''
    }
}
