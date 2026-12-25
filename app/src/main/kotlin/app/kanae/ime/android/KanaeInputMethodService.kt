package app.kanae.ime.android

import android.content.res.Configuration
import android.inputmethodservice.InputMethodService
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import app.kanae.bridge.InputEngine
import app.kanae.bridge.RustInputEngine
import app.kanae.ime.FieldPolicy
import app.kanae.ime.KeyboardController
import app.kanae.ime.QwertyChoice
import app.kanae.ui.KeyboardView
import app.kanae.ui.isTablet

class KanaeInputMethodService : InputMethodService() {
    private val owner = ImeLifecycleOwner()
    private lateinit var engine: InputEngine
    private lateinit var controller: KeyboardController

    override fun onCreate() {
        super.onCreate()
        owner.handle(Lifecycle.Event.ON_CREATE)
        engine = RustInputEngine()
        controller = KeyboardController(engine, InputConnectionSink(this), loadQwerty(), ::saveQwerty)
        updateScreen(resources.configuration)
    }

    override fun onCreateInputView(): View {
        window?.window?.decorView?.let {
            it.setViewTreeLifecycleOwner(owner)
            it.setViewTreeSavedStateRegistryOwner(owner)
        }
        return ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent {
                KanaeTheme {
                    KeyboardView(
                        state = controller.uiState,
                        onAction = controller::onAction,
                        modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars),
                        keyHeight = keyHeight(),
                    )
                }
            }
        }
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        controller.startField(FieldPolicy.of(info.inputType), restarting)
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
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        updateScreen(newConfig)
        super.onConfigurationChanged(newConfig)
    }

    /** 横画面でも入力先のアプリを隠さない */
    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onDestroy() {
        super.onDestroy()
        owner.handle(Lifecycle.Event.ON_DESTROY)
        engine.close()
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

    /** 配列の好みだけを保存する。打った内容はどこにも保存しない。 */
    private val preferences by lazy { getSharedPreferences("keyboard", MODE_PRIVATE) }

    private fun loadQwerty() = QwertyChoice(
        japanese = preferences.getBoolean(QWERTY_JAPANESE, false),
        latin = preferences.getBoolean(QWERTY_LATIN, false),
    )

    private fun saveQwerty(choice: QwertyChoice) = preferences.edit()
        .putBoolean(QWERTY_JAPANESE, choice.japanese)
        .putBoolean(QWERTY_LATIN, choice.latin)
        .apply()

    private companion object {
        const val QWERTY_JAPANESE = "qwerty_japanese"
        const val QWERTY_LATIN = "qwerty_latin"
    }
}
