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
import app.kanae.ime.FieldPolicy
import app.kanae.ime.KeyboardController
import app.kanae.ui.KeyboardView
import app.kanae.ui.isTablet

class KanaeInputMethodService : InputMethodService() {
    private val owner = ImeLifecycleOwner()
    private val preferences by lazy { KeyboardPreferences(this) }
    private lateinit var controller: KeyboardController

    override fun onCreate() {
        super.onCreate()
        owner.handle(Lifecycle.Event.ON_CREATE)
        controller = KeyboardController(
            SharedEngine.get(this), InputConnectionSink(this), HandlerDelay(), preferences.qwerty,
        ) { preferences.qwerty = it }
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
        // 設定画面で変えた値を、次に開いたときから使う
        SharedEngine.get(this).setLive(preferences.live)
        controller.startField(FieldPolicy.of(info.inputType, info.imeOptions), restarting)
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
}
