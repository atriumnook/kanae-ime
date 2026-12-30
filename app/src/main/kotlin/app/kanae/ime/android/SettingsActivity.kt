package app.kanae.ime.android

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import app.kanae.ime.AppSettings
import app.kanae.ime.Readiness
import app.kanae.ime.SettingsActions
import app.kanae.ime.SettingsScreen
import app.kanae.ime.SettingsStatus
import app.kanae.ui.isTablet

/** 設定。画面は [SettingsScreen] が描き、ここは端末や保存先とつなぐ。 */
class SettingsActivity : ComponentActivity() {
    private val preferences by lazy { KeyboardPreferences(this) }
    /** 打鍵の設定はキーボードの側からも変わるので、ここの [AppSettings.typing] は使わない */
    private var others by mutableStateOf(AppSettings())
    private var readiness by mutableStateOf(Readiness.IN_USE)
    private var speed by mutableStateOf(Measurement.log.touch.summary())
    private var crashes by mutableIntStateOf(0)
    /** ツールの「テーマ」から開いた回数。開いたままの画面でも、押すたびに外観へ移る */
    private var themeRequests by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        refresh()
        // 画面を回して作り直したときは、見ていたタブのままにする
        if (savedInstanceState == null) take(intent)
        val actions = SettingsActions(
            getReady = ::getReady,
            openDictionary = { startActivity(DictionaryActivity.intent(this)) },
            openLayouts = { startActivity(Intent(this, LayoutActivity::class.java)) },
            clearLearning = {
                SharedEngine.get(this).clearLearning()
                preferences.recentSymbols = emptyList()
            },
            readSpeed = { speed = Measurement.log.touch.summary() },
            copySpeed = { copy(Measurement.report(this)) },
            clearSpeed = { Measurement.restart(this); speed = null },
            copyCrashes = { copy(Troubles.read(this).joinToString("\n\n")) },
            clearCrashes = { Troubles.clear(this); crashes = Troubles.read(this).size },
        )
        setContent {
            KanaeTheme {
                Surface(Modifier.fillMaxSize()) {
                    SettingsScreen(others.copy(typing = preferences.typing), ::change, status(), actions, Modifier.safeDrawingPadding(), themeRequests)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        take(intent)
    }

    private fun take(intent: Intent) { if (intent.getBooleanExtra(THEME, false)) themeRequests++ }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    /** 入力方法の選択は別の窓で開き、この画面は止まらない。閉じると窓の手前に戻る */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) refresh()
    }

    private fun copy(text: String) {
        getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Kanae", text))
    }

    private fun refresh() {
        others = preferences.settings
        readiness = checkReadiness()
        speed = Measurement.log.touch.summary()
        crashes = Troubles.read(this).size
    }

    @Composable
    private fun status() = SettingsStatus(
        readiness,
        isKeyboardOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0,
        isTablet = isTablet(LocalConfiguration.current.smallestScreenWidthDp),
        opensKeyboard = LocalConfiguration.current.screenHeightDp >= TALL_DP,
        isZenzBroken = SharedZenz.isBroken, speed = speed, crashes = crashes,
    )

    private fun change(next: AppSettings) {
        val before = others.copy(typing = preferences.typing)
        preferences.settings = next
        others = next
        // 下の欄で、すぐ違いがわかるようにする
        val engine = SharedEngine.get(this)
        if (next.live != before.live) engine.setLive(next.live)
        if (next.omitMarks != before.omitMarks) engine.setLoose(next.omitMarks)
        if (next.zenz && !before.zenz) SharedZenz.prepare(this)
    }

    private fun checkReadiness(): Readiness {
        val enabled = getSystemService(InputMethodManager::class.java)?.enabledInputMethodList.orEmpty()
        val chosen = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD).orEmpty()
        return when {
            enabled.none { it.packageName == packageName } -> Readiness.DISABLED
            chosen.substringBefore('/') != packageName -> Readiness.NOT_CHOSEN
            else -> Readiness.IN_USE
        }
    }

    private fun getReady() {
        if (readiness == Readiness.DISABLED) startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        else getSystemService(InputMethodManager::class.java)?.showInputMethodPicker()
    }

    companion object {
        /** これより低い画面では、キーボードを出すと設定がほとんど見えない */
        private const val TALL_DP = 600
        private const val THEME = "theme"

        fun themeIntent(context: Context) = Intent(context, SettingsActivity::class.java).putExtra(THEME, true)
    }
}
