package app.kanae.ime.android

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.kanae.bridge.LiveSettings
import app.kanae.ime.KeyboardMemory
import app.kanae.ime.QwertyChoice
import app.kanae.ui.Hand
import app.kanae.ui.TypingSettings

/** 端末に残す設定。打った内容は、最近使った絵文字などのほかは保存しない。 */
internal class KeyboardPreferences(context: Context) : KeyboardMemory {
    private val store = context.getSharedPreferences("keyboard", Context.MODE_PRIVATE)

    override var qwerty: QwertyChoice
        get() = QwertyChoice(store.getBoolean("qwerty_japanese", false), store.getBoolean("qwerty_latin", false))
        set(value) = store.edit()
            .putBoolean("qwerty_japanese", value.japanese)
            .putBoolean("qwerty_latin", value.latin)
            .apply()

    override var recentSymbols: List<String>
        get() = store.getString("recent_symbols", null)?.split('\t').orEmpty()
        set(value) = store.edit().putString("recent_symbols", value.takeIf { it.isNotEmpty() }?.joinToString("\t")).apply()

    /** 設定画面で変えると、開いているキーボードにもすぐ伝わる */
    var typing: TypingSettings
        get() = shared ?: loadTyping().also { shared = it }
        set(value) {
            shared = value
            store.edit()
                .putBoolean("haptics", value.haptics)
                .putBoolean("sound", value.sound)
                .putInt("height_percent", value.heightPercent)
                .putInt("flick_dp", value.flickDp)
                .putString("hand", value.hand.name)
                .putBoolean("auto_capitalize", value.autoCapitalize)
                .apply()
        }

    private fun loadTyping(): TypingSettings {
        val default = TypingSettings()
        return TypingSettings(
            haptics = store.getBoolean("haptics", default.haptics),
            sound = store.getBoolean("sound", default.sound),
            heightPercent = store.getInt("height_percent", default.heightPercent).coerceIn(TypingSettings.HEIGHT_RANGE),
            flickDp = store.getInt("flick_dp", default.flickDp).coerceIn(TypingSettings.FLICK_RANGE),
            hand = Hand.entries.find { it.name == store.getString("hand", null) } ?: default.hand,
            autoCapitalize = store.getBoolean("auto_capitalize", default.autoCapitalize),
        )
    }

    var live: LiveSettings
        get() {
            val default = LiveSettings()
            return LiveSettings(
                enabled = store.getBoolean("live_enabled", default.enabled),
                delayMs = store.getInt("live_delay_ms", default.delayMs),
                minChars = store.getInt("live_min_chars", default.minChars),
            )
        }
        set(value) = store.edit()
            .putBoolean("live_enabled", value.enabled)
            .putInt("live_delay_ms", value.delayMs)
            .putInt("live_min_chars", value.minChars)
            .apply()

    private companion object {
        /** キーボードと設定画面は同じプロセスで動くので、1つを共有する */
        var shared by mutableStateOf<TypingSettings?>(null)
    }
}
