package app.kanae.ime.android

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.kanae.bridge.LiveSettings
import app.kanae.bridge.Phrase
import app.kanae.ime.KeyboardMemory
import app.kanae.ime.QwertyChoice
import app.kanae.ui.FloatPlace
import app.kanae.ui.Hand
import app.kanae.ui.SplitCenter
import app.kanae.ui.TypingSettings

/** 端末に残す設定。打った内容は、最近使った絵文字などのほかは保存しない。 */
internal class KeyboardPreferences(private val context: Context) : KeyboardMemory {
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

    override var phrases: List<Phrase>
        get() = SharedEngine.userStore(context).data.phrases
        set(value) = with(SharedEngine.userStore(context)) { data = data.copy(phrases = value) }

    override var splitCenter: SplitCenter
        get() = SplitCenter.entries.find { it.name == store.getString("split_center", null) } ?: SplitCenter.ARROWS
        set(value) = store.edit().putString("split_center", value.name).apply()

    /** 浮かせたキーボードの場所。画面の大きさは端末ごとに違うので、書き出しには含めない */
    var floatPlace: FloatPlace
        get() = FloatPlace(store.getFloat("float_x", 1f).coerceIn(0f, 1f), store.getFloat("float_y", 1f).coerceIn(0f, 1f))
        set(value) = store.edit().putFloat("float_x", value.x).putFloat("float_y", value.y).apply()

    /** コピーした文を、しばらく覚えておく */
    var clipHistory: Boolean
        get() = store.getBoolean("clip_history", true)
        set(value) = store.edit().putBoolean("clip_history", value).apply()

    /** 書き出しに含める設定。変えたことのあるものだけ */
    val exported: Map<String, String>
        get() = store.all.filterKeys { it in SWITCHES || it in NUMBERS || it == "hand" }.mapValues { "${it.value}" }

    /** 知らない項目や、値の形が違うものは飛ばす */
    fun import(settings: Map<String, String>) {
        store.edit().apply {
            for ((key, value) in settings) when (key) {
                in SWITCHES -> value.toBooleanStrictOrNull()?.let { putBoolean(key, it) }
                in NUMBERS -> value.toIntOrNull()?.let { putInt(key, it) }
                "hand" -> putString(key, value)
            }
        }.apply()
        shared = null
    }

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
                .putBoolean("shift_space", value.shiftSpace)
                .putBoolean("floating", value.floating)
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
            shiftSpace = store.getBoolean("shift_space", default.shiftSpace),
            floating = store.getBoolean("floating", default.floating),
        )
    }

    var live: LiveSettings
        get() {
            val default = LiveSettings()
            return LiveSettings(
                enabled = store.getBoolean("live_enabled", default.enabled),
                delayMs = store.getInt("live_delay_ms", default.delayMs).coerceIn(150, 400),
                minChars = store.getInt("live_min_chars", default.minChars).coerceIn(1, 8),
            )
        }
        set(value) = store.edit()
            .putBoolean("live_enabled", value.enabled)
            .putInt("live_delay_ms", value.delayMs)
            .putInt("live_min_chars", value.minChars)
            .apply()

    private companion object {
        val SWITCHES = setOf("qwerty_japanese", "qwerty_latin", "clip_history", "haptics", "sound", "auto_capitalize", "shift_space", "live_enabled")
        val NUMBERS = setOf("height_percent", "flick_dp", "live_delay_ms", "live_min_chars")

        /** キーボードと設定画面は同じプロセスで動くので、1つを共有する */
        var shared by mutableStateOf<TypingSettings?>(null)
    }
}
