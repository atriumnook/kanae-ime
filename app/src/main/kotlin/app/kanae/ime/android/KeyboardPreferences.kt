package app.kanae.ime.android

import android.content.Context
import android.content.SharedPreferences
import android.os.UserManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.kanae.bridge.BadTableException
import app.kanae.bridge.LetterTable
import app.kanae.bridge.LiveSettings
import app.kanae.bridge.Phrase
import app.kanae.bridge.Pin
import app.kanae.bridge.RomajiRule
import app.kanae.bridge.Tables
import app.kanae.ime.AppSettings
import app.kanae.ime.CLIP_HOURS
import app.kanae.ime.KeyboardMemory
import app.kanae.ui.CandidateSize
import app.kanae.ui.FloatPlace
import app.kanae.ui.Hand
import app.kanae.ui.LetterLayout
import app.kanae.ui.QwertyChoice
import app.kanae.ui.Shade
import app.kanae.ui.SplitCenter
import app.kanae.ui.SplitMode
import app.kanae.ui.Tool
import app.kanae.ui.TypingSettings

/** 再起動してから、まだ一度もロックを外していない。アプリの保存場所は暗号化されたままで読めない */
internal fun Context.isLocked(): Boolean = getSystemService(UserManager::class.java)?.isUserUnlocked == false

/**
 * 端末に残す設定。打った内容は、最近使った絵文字などのほかは保存しない。
 * ロックを外す前は、個人のことを含まない打鍵の設定の写しだけを読む。
 */
internal class KeyboardPreferences(private val context: Context) : KeyboardMemory {
    val isLocked = context.isLocked()
    private val copy by lazy { context.createDeviceProtectedStorageContext().getSharedPreferences("locked", Context.MODE_PRIVATE) }
    private val store = if (isLocked) copy else context.getSharedPreferences("keyboard", Context.MODE_PRIVATE)

    override var qwerty: QwertyChoice
        get() = typing.qwerty
        set(value) { typing = typing.copy(qwerty = value) }

    override var tabletQwerty: QwertyChoice
        get() = typing.tabletQwerty
        set(value) { typing = typing.copy(tabletQwerty = value) }

    override var split: SplitMode
        get() = typing.split
        set(value) { typing = typing.copy(split = value) }

    override var recentSymbols: List<String>
        get() = store.getString("recent_symbols", null)?.split('\t').orEmpty()
        set(value) = store.edit().putString("recent_symbols", value.takeIf { it.isNotEmpty() }?.joinToString("\t")).apply()

    override var phrases: List<Phrase>
        get() = SharedEngine.userStore(context).data.phrases
        set(value) = with(SharedEngine.userStore(context)) { data = data.copy(phrases = value) }

    override var pins: List<Pin>
        get() = SharedEngine.userStore(context).data.pins
        set(value) = with(SharedEngine.userStore(context)) { data = data.copy(pins = value) }

    /** ファイルから読み込んだ英字の並び。1つだけ持つ */
    var customLetters: LetterLayout?
        get() = store.getString("custom_letters", null)?.let { json ->
            try { Tables.parseLetters(json).let { LetterLayout(it.name, it.rows) } } catch (_: BadTableException) { null }
        }
        set(value) {
            store.edit().putString("custom_letters", value?.let { Tables.lettersJson(LetterTable(it.name, it.rows)) }).apply()
            shared = null
        }

    /** 組み込みのローマ字表に重ねる規則 */
    var romaji: List<RomajiRule>
        get() = store.getString("romaji", null)?.let { json ->
            try { Tables.parseRomaji(json) } catch (_: BadTableException) { null }
        }.orEmpty()
        set(value) {
            store.edit().putString("romaji", value.takeIf { it.isNotEmpty() }?.let(Tables::romajiJson)).apply()
            SharedEngine.get(context).setRomajiRules(value)
        }

    override var splitCenter: SplitCenter
        get() = SplitCenter.entries.find { it.name == store.getString("split_center", null) } ?: SplitCenter.ARROWS
        set(value) = store.edit().putString("split_center", value.name).apply()

    /** 浮かせたキーボードの場所。画面の大きさは端末ごとに違うので、書き出しには含めない */
    var floatPlace: FloatPlace
        get() = FloatPlace(store.getFloat("float_x", 1f).coerceIn(0f, 1f), store.getFloat("float_y", 1f).coerceIn(0f, 1f))
        set(value) = store.edit().putFloat("float_x", value.x).putFloat("float_y", value.y).apply()

    /** コピーした文を、しばらく覚えておく */
    val clipHistory: Boolean get() = !isLocked && store.getBoolean("clip_history", true)
    /** 覚えておく時間 */
    val clipHours: Int get() = store.getInt("clip_hours", CLIP_HOURS.first()).takeIf { it in CLIP_HOURS } ?: CLIP_HOURS.first()
    /** 端末内AIで、前の文に合う候補を選び直す */
    val zenz: Boolean get() = !isLocked && store.getBoolean("zenz", true)
    /** 濁点や小さい字を省いた読みでも引く */
    val omitMarks: Boolean get() = store.getBoolean("omit_marks", true)

    /** 設定画面で変えるもの */
    var settings: AppSettings
        get() = AppSettings(typing, live, omitMarks, zenz, clipHistory, clipHours)
        set(value) {
            if (value.typing != typing) typing = value.typing
            live = value.live
            store.edit()
                .putBoolean("omit_marks", value.omitMarks)
                .putBoolean("zenz", value.zenz)
                .putBoolean("clip_history", value.clipHistory)
                .putInt("clip_hours", value.clipHours)
                .apply()
        }

    /** 書き出しに含める設定。変えたことのあるものだけ */
    val exported: Map<String, String>
        get() = store.all.filterKeys { it in SWITCHES || it in NUMBERS || it in TEXTS }.mapValues { "${it.value}" }

    /** 知らない項目や、値の形が違うものは飛ばす */
    fun import(settings: Map<String, String>) {
        store.edit().apply {
            for ((key, value) in settings) when (key) {
                in SWITCHES -> value.toBooleanStrictOrNull()?.let { putBoolean(key, it) }
                in NUMBERS -> value.toIntOrNull()?.let { putInt(key, it) }
                in TEXTS -> putString(key, value)
            }
        }.apply()
        shared = null
        copyForLocked()
        SharedEngine.get(context).apply { setLive(live); setLoose(omitMarks); setRomajiRules(romaji) }
    }

    /** 設定画面で変えると、開いているキーボードにもすぐ伝わる */
    var typing: TypingSettings
        get() = shared ?: loadTyping().also { shared = it }
        set(value) {
            shared = value
            write(store, value)
            if (!isLocked) write(copy, value)
        }

    /** ロックを外す前に使う写しを、いまの設定に合わせる */
    fun copyForLocked() { if (!isLocked) write(copy, typing) }

    private fun write(store: SharedPreferences, value: TypingSettings) = store.edit()
        .putBoolean("qwerty_japanese", value.qwerty.japanese)
        .putBoolean("qwerty_latin", value.qwerty.latin)
        .putBoolean("tablet_qwerty_japanese", value.tabletQwerty.japanese)
        .putBoolean("tablet_qwerty_latin", value.tabletQwerty.latin)
        .putString("split_mode", value.split.name)
        .putBoolean("haptics", value.haptics)
        .putBoolean("sound", value.sound)
        .putInt("height_percent", value.heightPercent)
        .putInt("flick_dp", value.flickDp)
        .putString("hand", value.hand.name)
        .putBoolean("auto_capitalize", value.autoCapitalize)
        .putBoolean("shift_space", value.shiftSpace)
        .putBoolean("floating", value.floating)
        .putBoolean("hold_symbols", value.holdSymbols)
        .putBoolean("multi_tap", value.multiTap)
        .putBoolean("english_words", value.englishWords)
        .putString("shade", value.shade.name)
        .putBoolean("wallpaper_colors", value.wallpaperColors)
        .putInt("radius_dp", value.radiusDp)
        .putInt("floating_percent", value.floatingPercent)
        .putString("candidate_size", value.candidateSize.name)
        .putBoolean("flick_guide", value.flickGuide)
        .putBoolean("flick_marks", value.flickMarks)
        .putBoolean("tablet_hold", value.tabletHold)
        .putBoolean("menu_while_typing", value.menuWhileTyping)
        .putString("tools", value.tools.joinToString(","))
        .putString("tablet_tools", value.tabletTools.joinToString(","))
        .putString("letters", value.letters.name)
        .putString("hard_letters", value.hardLetters.name)
        .apply()

    private fun loadTyping(): TypingSettings {
        val default = TypingSettings()
        val layouts = LetterLayout.BUILTIN + listOfNotNull(customLetters)
        fun letters(key: String) = layouts.find { it.name == store.getString(key, null) } ?: LetterLayout.QWERTY
        fun kinds(key: String, default: QwertyChoice) =
            QwertyChoice(store.getBoolean("${key}_japanese", default.japanese), store.getBoolean("${key}_latin", default.latin))
        return TypingSettings(
            qwerty = kinds("qwerty", default.qwerty),
            tabletQwerty = kinds("tablet_qwerty", default.tabletQwerty),
            split = SplitMode.entries.find { it.name == store.getString("split_mode", null) } ?: default.split,
            haptics = store.getBoolean("haptics", default.haptics),
            sound = store.getBoolean("sound", default.sound),
            heightPercent = store.getInt("height_percent", default.heightPercent).coerceIn(TypingSettings.HEIGHT_RANGE),
            flickDp = store.getInt("flick_dp", default.flickDp).coerceIn(TypingSettings.FLICK_RANGE),
            hand = Hand.entries.find { it.name == store.getString("hand", null) } ?: default.hand,
            autoCapitalize = store.getBoolean("auto_capitalize", default.autoCapitalize),
            shiftSpace = store.getBoolean("shift_space", default.shiftSpace),
            floating = store.getBoolean("floating", default.floating),
            holdSymbols = store.getBoolean("hold_symbols", default.holdSymbols),
            multiTap = store.getBoolean("multi_tap", default.multiTap),
            englishWords = store.getBoolean("english_words", default.englishWords),
            shade = Shade.entries.find { it.name == store.getString("shade", null) } ?: default.shade,
            wallpaperColors = store.getBoolean("wallpaper_colors", default.wallpaperColors),
            radiusDp = store.getInt("radius_dp", default.radiusDp).coerceIn(TypingSettings.RADIUS_RANGE),
            floatingPercent = store.getInt("floating_percent", default.floatingPercent).coerceIn(TypingSettings.FLOATING_RANGE),
            candidateSize = CandidateSize.entries.find { it.name == store.getString("candidate_size", null) } ?: default.candidateSize,
            flickGuide = store.getBoolean("flick_guide", default.flickGuide),
            flickMarks = store.getBoolean("flick_marks", default.flickMarks),
            tabletHold = store.getBoolean("tablet_hold", default.tabletHold),
            menuWhileTyping = store.getBoolean("menu_while_typing", default.menuWhileTyping),
            tools = Tool.parse(store.getString("tools", null), default.tools),
            tabletTools = Tool.parse(store.getString("tablet_tools", null), default.tabletTools),
            letters = letters("letters"),
            hardLetters = letters("hard_letters"),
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

    companion object {
        private val SWITCHES = setOf(
            "qwerty_japanese", "qwerty_latin", "tablet_qwerty_japanese", "tablet_qwerty_latin", "clip_history", "haptics", "sound", "auto_capitalize", "shift_space", "live_enabled",
            "hold_symbols", "multi_tap", "english_words", "wallpaper_colors", "zenz", "flick_guide", "flick_marks", "omit_marks", "tablet_hold", "menu_while_typing",
        )
        private val NUMBERS = setOf("height_percent", "flick_dp", "live_delay_ms", "live_min_chars", "radius_dp", "floating_percent", "clip_hours")
        private val TEXTS = setOf("hand", "shade", "letters", "hard_letters", "custom_letters", "romaji", "candidate_size", "split_mode", "tools", "tablet_tools")

        /** ロックを解除すると設定の置き場所が替わるので、読み直す */
        fun forget() { shared = null }

        /** キーボードと設定画面は同じプロセスで動くので、1つを共有する */
        private var shared by mutableStateOf<TypingSettings?>(null)
    }
}
