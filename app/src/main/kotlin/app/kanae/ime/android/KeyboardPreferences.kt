package app.kanae.ime.android

import android.content.Context
import app.kanae.bridge.LiveSettings
import app.kanae.ime.QwertyChoice

/** 端末に残す設定。打った内容はここには保存しない。 */
internal class KeyboardPreferences(context: Context) {
    private val store = context.getSharedPreferences("keyboard", Context.MODE_PRIVATE)

    var qwerty: QwertyChoice
        get() = QwertyChoice(store.getBoolean("qwerty_japanese", false), store.getBoolean("qwerty_latin", false))
        set(value) = store.edit()
            .putBoolean("qwerty_japanese", value.japanese)
            .putBoolean("qwerty_latin", value.latin)
            .apply()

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
}
