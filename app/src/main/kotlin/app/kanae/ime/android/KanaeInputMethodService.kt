package app.kanae.ime.android

import android.content.BroadcastReceiver
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Paint
import android.graphics.Rect
import android.inputmethodservice.InputMethodService
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InlineSuggestionsRequest
import android.view.inputmethod.InlineSuggestionsResponse
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect as ComposeRect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import app.kanae.ime.FieldPolicy
import app.kanae.ime.HardKeyResult
import app.kanae.ime.KeyboardController
import app.kanae.ime.KeyboardMemory
import app.kanae.ui.FloatingKeyboard
import app.kanae.ui.KeyAction
import app.kanae.ui.KeyboardUiState
import app.kanae.ui.KeyboardView
import app.kanae.ui.SymbolBook
import app.kanae.ui.TypingSettings
import app.kanae.ui.isTablet
import kotlin.concurrent.thread

class KanaeInputMethodService : InputMethodService() {
    private val owner = ImeLifecycleOwner()
    private lateinit var preferences: KeyboardPreferences
    private lateinit var controller: KeyboardController
    private var symbols by mutableStateOf(SymbolBook())
    private var view: View? = null
    private val inline by lazy { InlineSuggestions(this) }
    private val clipboard by lazy { getSystemService(ClipboardManager::class.java) }
    /** いまの入力欄を、[controller] に知らせたか */
    private var begun = false
    /** 外付けキーボードから受け取ったキー。離したときも、押したときと同じ相手に渡す */
    private val taken = mutableMapOf<Int, HardKeyResult>()
    /** 浮かせたキーボードが占めている範囲。ここだけがタップを受ける */
    private val floatingBounds = Rect()
    /** いま配っているタッチが起きた時刻。配り終えたら null */
    private var touchedAt: Long? = null
    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener(::onCopied)
    private var listensUnlock = false
    private val unlockListener = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = onUnlocked()
    }

    override fun onCreate() {
        super.onCreate()
        owner.handle(Lifecycle.Event.ON_CREATE)
        Measurement.begin(this)
        connect()
        // 聞き始めるまでの間に外れることもあるので、聞き始めてから確かめ直す
        if (preferences.isLocked) {
            listensUnlock = true
            registerReceiver(unlockListener, IntentFilter(Intent.ACTION_USER_UNLOCKED))
            if (!isLocked()) onUnlocked()
        }
        clipboard.addPrimaryClipChangedListener(clipListener)
        // 端末の書体にあるかを1つずつ調べるので、キーボードを出すのを待たせない
        thread(name = "symbols") {
            val paint = Paint()
            val book = assets.open("symbols.tsv").bufferedReader().use { SymbolBook.parse(it.readText(), paint::hasGlyph) }
            Handler(Looper.getMainLooper()).post { symbols = book }
        }
    }

    private fun connect() {
        KeyboardPreferences.forget()
        preferences = KeyboardPreferences(this).apply { copyForLocked() }
        val memory = if (preferences.isLocked) KeyboardMemory.Volatile() else preferences
        val corrector = ZenzCorrector(this) { preferences.zenz }
        controller = KeyboardController(SharedEngine.get(this), InputConnectionSink(this), HandlerDelay(), memory, corrector)
        updateScreen(resources.configuration)
    }

    /** ロックが外れたら、本物の変換エンジンと、自分の設定につなぎ直す */
    private fun onUnlocked() {
        if (!preferences.isLocked) return
        if (begun) controller.finishField()
        connect()
        if (view != null) setInputView(onCreateInputView())
        val info = currentInputEditorInfo
        if (begun && info != null) begin(info, restarting = false)
    }

    override fun onCreateInputView(): View {
        window?.window?.decorView?.let {
            it.setViewTreeLifecycleOwner(owner)
            it.setViewTreeSavedStateRegistryOwner(owner)
        }
        return ComposeView(this).apply {
            view = this
            val feedback = ViewKeyFeedback(this) { preferences.typing }
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent {
                val typing = preferences.typing
                // 設定画面の欄に打ちながら変えたとき、開いたままのキーボードにも効かせる
                SideEffect { apply(typing) }
                KanaeTheme(typing) {
                    @Composable
                    fun Keyboard(modifier: Modifier) = KeyboardView(
                        state = controller.uiState,
                        onAction = ::onAction,
                        modifier = modifier.then(touchClock),
                        keyHeight = keyHeight(),
                        settings = preferences.typing,
                        symbols = symbols,
                        feedback = feedback,
                        suggestions = inline.content,
                    )
                    if (floats(controller.uiState)) {
                        FloatingKeyboard(
                            place = preferences.floatPlace,
                            onMoved = { preferences.floatPlace = it },
                            onBounds = ::onFloatingBounds,
                            modifier = Modifier.windowInsetsPadding(WindowInsets.systemBars),
                            opacity = preferences.typing.floatingPercent / 100f,
                        ) { Keyboard(Modifier) }
                    } else {
                        Keyboard(Modifier.windowInsetsPadding(WindowInsets.navigationBars))
                    }
                }
            }
        }
    }

    /** 外付けキーボードで打っている間は、候補バーだけを下に出す */
    private fun floats(state: KeyboardUiState) = state.isFloating && !state.isBarOnly

    private fun onFloatingBounds(bounds: ComposeRect) {
        val root = view ?: return
        val origin = IntArray(2).also(root::getLocationInWindow)
        val next = Rect(bounds.left.toInt(), bounds.top.toInt(), bounds.right.toInt(), bounds.bottom.toInt()).apply { offset(origin[0], origin[1]) }
        if (next == floatingBounds) return
        floatingBounds.set(next)
        // onComputeInsets は、画面を並べ直すときにだけ呼ばれる
        root.requestLayout()
    }

    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        if (!isInputViewShown || !floats(controller.uiState)) return
        // 入力先のアプリは画面全体を使い、キーボードの外のタップもアプリに届く
        val height = window?.window?.decorView?.height ?: return
        outInsets.contentTopInsets = height
        outInsets.visibleTopInsets = height
        outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_REGION
        outInsets.touchableRegion.set(floatingBounds)
    }

    private fun onAction(action: KeyAction) {
        when (action) {
            is KeyAction.SetHand -> preferences.typing = preferences.typing.copy(hand = action.hand)
            KeyAction.ToggleHold -> preferences.typing = with(preferences.typing) { copy(tabletHold = !tabletHold) }
            is KeyAction.SetTools -> preferences.typing = preferences.typing.withTools(controller.uiState.canFloat, action.tools)
            KeyAction.ToggleFloating -> {
                preferences.typing = preferences.typing.copy(floating = !preferences.typing.floating)
                updateScreen(resources.configuration)
            }
            // 設定も辞書も、ロックを外すまでは開けない
            KeyAction.OpenSettings, KeyAction.OpenTheme, KeyAction.OpenDictionary, KeyAction.RegisterWord -> if (!preferences.isLocked) openScreen(action)
            else -> timed { controller.onAction(action) }
        }
    }

    private fun openScreen(action: KeyAction) {
        when (action) {
            KeyAction.OpenSettings -> startActivity(Intent(this, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            KeyAction.OpenTheme -> open(SettingsActivity.themeIntent(this))
            KeyAction.OpenDictionary -> open(DictionaryActivity.intent(this))
            KeyAction.RegisterWord -> {
                val text = currentInputConnection?.getSelectedText(0)?.toString().orEmpty().take(MAX_WORD)
                open(DictionaryActivity.intent(this, text, SharedEngine.get(this).readingOf(text).orEmpty()))
            }
            else -> Unit
        }
    }

    private fun open(intent: Intent) = startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))

    /** キーより先にタッチを見て、起きた時刻を覚える。長押しのくり返しのように、タッチと関係なく動くときは残さない */
    private val touchClock = Modifier.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                touchedAt = awaitPointerEvent(PointerEventPass.Initial).changes.maxOfOrNull { it.uptimeMillis }
                awaitPointerEvent(PointerEventPass.Final)
                touchedAt = null
            }
        }
    }

    /** 画面が変わったら、その描画が終わるまでの時間を測る */
    private fun timed(work: () -> Unit) {
        val start = SystemClock.uptimeMillis()
        val touched = touchedAt
        val before = controller.uiState
        work()
        if (controller.uiState == before || !isInputViewShown) return
        val log = Measurement.log
        log.work.add(SystemClock.uptimeMillis() - start)
        view?.viewTreeObserver?.registerFrameCommitCallback {
            val end = SystemClock.uptimeMillis()
            log.drawn.add(end - start)
            if (touched != null) log.touch.add(end - touched)
        }
    }

    override fun onCreateInlineSuggestionsRequest(uiExtras: Bundle): InlineSuggestionsRequest = inline.request()

    override fun onInlineSuggestionsResponse(response: InlineSuggestionsResponse): Boolean {
        inline.show(response)
        return true
    }

    override fun onFinishInput() {
        super.onFinishInput()
        // 画面に出さずに打っていたときは、onFinishInputView が呼ばれない
        if (begun) controller.finishField()
        begun = false
        taken.clear()
        inline.clear()
    }

    /** パスワード管理アプリなどが秘密の印を付けたものは覚えない */
    private fun onCopied() {
        if (!preferences.clipHistory) return
        val clip = clipboard.primaryClip ?: return
        if (clip.description.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true) return
        // 文字だけを見る。画像やファイルの中身は読みに行かない
        clip.getItemAt(0)?.text?.let { controller.onCopied(it.toString()) }
    }

    /** 外付けキーボードなら、画面に何も出ていなくても打ち始められる */
    override fun onStartInput(info: EditorInfo, restarting: Boolean) {
        super.onStartInput(info, restarting)
        begin(info, restarting)
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        // 打ち始めてから画面に出たときは、打ちかけの文字を残す
        if (!begun) begin(info, restarting)
        owner.handle(Lifecycle.Event.ON_RESUME)
    }

    private fun begin(info: EditorInfo, restarting: Boolean) {
        begun = true
        // 設定画面で変えた値を、次に開いたときから使う
        SharedEngine.get(this).setLive(preferences.live)
        apply(preferences.typing)
        controller.clipHours = preferences.clipHours
        updateScreen(resources.configuration)
        if (!preferences.clipHistory) controller.clearClips()
        if (preferences.zenz) SharedZenz.prepare(this)
        controller.startField(
            FieldPolicy.of(info.inputType, info.imeOptions, info.privateImeOptions),
            restarting, hasSelection = info.initialSelStart != info.initialSelEnd,
        )
    }

    private fun apply(typing: TypingSettings) {
        controller.autoCapitalize = typing.autoCapitalize
        controller.shiftSpace = typing.shiftSpace
        controller.suggestsWords = typing.englishWords
        controller.refreshLayout()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        controller.finishField()
        begun = false
        owner.handle(Lifecycle.Event.ON_STOP)
    }

    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int,
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        // 未確定の範囲がない通知は、確定直後に遅れて届くことがあるので無視する
        val left = candidatesStart >= 0 && (newSelStart !in candidatesStart..candidatesEnd || newSelEnd !in candidatesStart..candidatesEnd)
        if (left) {
            currentInputConnection?.finishComposingText()
            controller.onCursorLeftComposition()
        }
        controller.onSelectionChanged(hasSelection = newSelStart != newSelEnd)
    }

    /** Android は、外付けキーボードをつなぐと画面のキーボードを出さない。代わりに候補バーを出す */
    override fun onEvaluateInputViewShown(): Boolean {
        val showsKeys = super.onEvaluateInputViewShown()
        if (::controller.isInitialized) controller.setHardware(!showsKeys)
        return true
    }

    override fun onShowInputRequested(flags: Int, configChange: Boolean): Boolean =
        super.onShowInputRequested(flags, configChange) || controller.uiState.hasHardware

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val info = currentInputEditorInfo
        val connection = currentInputConnection
        // ゲームや端末エミュレーターのように、キーをそのまま使うアプリには手を出さない
        val key = hardKeyOf(event, preferences.typing.hardLetters).takeIf { info != null && connection != null && info.inputType != InputType.TYPE_NULL }
            ?: return super.onKeyDown(keyCode, event)
        // 候補バーを閉じただけなら、日本語と英字の別はそのまま
        if (!begun) begin(info, restarting = true)
        var result = HardKeyResult.PASS
        timed { result = controller.onHardKey(key) }
        when (result) {
            HardKeyResult.PASS -> {
                taken.remove(keyCode)
                return super.onKeyDown(keyCode, event)
            }
            HardKeyResult.RESEND -> connection.sendKeyEvent(event)
            HardKeyResult.HANDLED -> if (controller.uiState.isComposing && !isInputViewShown) requestShowSelf(0)
        }
        taken[keyCode] = result
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        val result = taken.remove(keyCode) ?: return super.onKeyUp(keyCode, event)
        if (result == HardKeyResult.RESEND) currentInputConnection?.sendKeyEvent(event)
        return true
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        updateScreen(newConfig)
        super.onConfigurationChanged(newConfig)
    }

    /** 横画面でも入力先のアプリを隠さない */
    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onDestroy() {
        super.onDestroy()
        clipboard.removePrimaryClipChangedListener(clipListener)
        if (listensUnlock) unregisterReceiver(unlockListener)
        owner.handle(Lifecycle.Event.ON_DESTROY)
    }

    private fun updateScreen(config: Configuration) = controller.setScreen(
        tablet = isTablet(config.smallestScreenWidthDp),
        landscape = config.orientation == Configuration.ORIENTATION_LANDSCAPE,
        floating = preferences.typing.floating,
    )

    /** スマートフォンの横画面では、入力欄が見えるように低くする */
    private fun keyHeight() = with(resources.configuration) {
        when {
            floats(controller.uiState) -> 48.dp
            isTablet(smallestScreenWidthDp) -> 54.dp
            orientation == Configuration.ORIENTATION_LANDSCAPE -> 36.dp
            else -> 52.dp
        }
    }

    companion object {
        /** 登録する語として読み取る長さ */
        private const val MAX_WORD = 100
    }
}
