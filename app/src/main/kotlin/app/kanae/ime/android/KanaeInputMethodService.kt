package app.kanae.ime.android

import android.content.ClipboardManager
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Paint
import android.inputmethodservice.InputMethodService
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InlineSuggestionsRequest
import android.view.inputmethod.InlineSuggestionsResponse
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import app.kanae.ime.FieldPolicy
import app.kanae.ime.KeyTimer
import app.kanae.ime.KeyboardController
import app.kanae.ui.KeyAction
import app.kanae.ui.KeyboardView
import app.kanae.ui.SymbolBook
import app.kanae.ui.isTablet
import kotlin.concurrent.thread

class KanaeInputMethodService : InputMethodService() {
    private val owner = ImeLifecycleOwner()
    private val preferences by lazy { KeyboardPreferences(this) }
    private lateinit var controller: KeyboardController
    private var symbols by mutableStateOf(SymbolBook())
    private var view: View? = null
    private val inline by lazy { InlineSuggestions(this) }
    private val clipboard by lazy { getSystemService(ClipboardManager::class.java) }
    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener(::onCopied)

    override fun onCreate() {
        super.onCreate()
        owner.handle(Lifecycle.Event.ON_CREATE)
        controller = KeyboardController(SharedEngine.get(this), InputConnectionSink(this), HandlerDelay(), preferences)
        updateScreen(resources.configuration)
        clipboard.addPrimaryClipChangedListener(clipListener)
        // 端末の書体にあるかを1つずつ調べるので、キーボードを出すのを待たせない
        thread(name = "symbols") {
            val paint = Paint()
            val book = assets.open("symbols.tsv").bufferedReader().use { SymbolBook.parse(it.readText(), paint::hasGlyph) }
            Handler(Looper.getMainLooper()).post { symbols = book }
        }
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
                KanaeTheme {
                    KeyboardView(
                        state = controller.uiState,
                        onAction = ::onAction,
                        modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars),
                        keyHeight = keyHeight(),
                        settings = preferences.typing,
                        symbols = symbols,
                        feedback = feedback,
                        suggestions = inline.content,
                    )
                }
            }
        }
    }

    private fun onAction(action: KeyAction) {
        when (action) {
            is KeyAction.SetHand -> preferences.typing = preferences.typing.copy(hand = action.hand)
            KeyAction.OpenSettings -> startActivity(Intent(this, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            KeyAction.OpenDictionary -> open(DictionaryActivity.intent(this))
            KeyAction.RegisterWord -> {
                val text = currentInputConnection?.getSelectedText(0)?.toString().orEmpty().take(MAX_WORD)
                open(DictionaryActivity.intent(this, text, SharedEngine.get(this).readingOf(text).orEmpty()))
            }
            else -> timed { controller.onAction(action) }
        }
    }

    private fun open(intent: Intent) = startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))

    /** 画面が変わったら、その描画が終わるまでの時間を測る */
    private fun timed(work: () -> Unit) {
        val start = SystemClock.uptimeMillis()
        val before = controller.uiState
        work()
        if (controller.uiState == before) return
        view?.viewTreeObserver?.registerFrameCommitCallback { keyTimer.add(SystemClock.uptimeMillis() - start) }
    }

    override fun onCreateInlineSuggestionsRequest(uiExtras: Bundle): InlineSuggestionsRequest = inline.request()

    override fun onInlineSuggestionsResponse(response: InlineSuggestionsResponse): Boolean {
        inline.show(response)
        return true
    }

    override fun onFinishInput() {
        super.onFinishInput()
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

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        // 設定画面で変えた値を、次に開いたときから使う
        SharedEngine.get(this).setLive(preferences.live)
        controller.autoCapitalize = preferences.typing.autoCapitalize
        if (!preferences.clipHistory) controller.clearClips()
        controller.startField(
            FieldPolicy.of(info.inputType, info.imeOptions, info.privateImeOptions), restarting, hasSelection = info.initialSelStart != info.initialSelEnd,
        )
        owner.handle(Lifecycle.Event.ON_RESUME)
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        controller.finishField()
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

    override fun onConfigurationChanged(newConfig: Configuration) {
        updateScreen(newConfig)
        super.onConfigurationChanged(newConfig)
    }

    /** 横画面でも入力先のアプリを隠さない */
    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onDestroy() {
        super.onDestroy()
        clipboard.removePrimaryClipChangedListener(clipListener)
        owner.handle(Lifecycle.Event.ON_DESTROY)
    }

    private fun updateScreen(config: Configuration) = controller.setScreen(
        tablet = isTablet(config.smallestScreenWidthDp),
        landscape = config.orientation == Configuration.ORIENTATION_LANDSCAPE,
    )

    /** スマートフォンの横画面では、入力欄が見えるように低くする */
    private fun keyHeight() = with(resources.configuration) {
        when {
            isTablet(smallestScreenWidthDp) -> 54.dp
            orientation == Configuration.ORIENTATION_LANDSCAPE -> 36.dp
            else -> 52.dp
        }
    }

    companion object {
        /** 登録する語として読み取る長さ */
        private const val MAX_WORD = 100
        /** 設定画面に出す。端末の中だけに、最近の分を持つ */
        internal val keyTimer = KeyTimer()
    }
}
