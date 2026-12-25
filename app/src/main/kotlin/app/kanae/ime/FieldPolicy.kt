package app.kanae.ime

import app.kanae.bridge.Language
import app.kanae.ui.EnterKind
import app.kanae.ui.Keypad

/**
 * 入力欄ごとの扱い。
 *
 * [isDirect] の欄では打った文字をそのまま送り、変換エンジンに一切渡さない。
 * 候補・予測・学習・クリップボードの表示はどれもエンジンか候補バーを通るので、これで全部止まる。
 * [isPrivate] の欄では変換はするが、学習の記録も利用もしない(ブラウザのシークレットタブなど)。
 * [isReading] の欄は単語の読みを入れるところで、打った仮名を勝手に変換しない。
 */
data class FieldPolicy(
    val isDirect: Boolean,
    val startsInLatin: Boolean,
    val isPrivate: Boolean = false,
    /** 英字で、単語の候補を出してよい */
    val suggestsWords: Boolean = false,
    /** 数字だけの欄なら、出すテンキーの種類 */
    val keypad: Keypad? = null,
    val enter: EnterKind = EnterKind.NEWLINE,
    val isReading: Boolean = false,
) {
    /** アプリごとに決めた [language] で始める。決めていなければ null */
    fun startingIn(language: Language?) =
        if (isDirect || isReading || language == null) this else copy(startsInLatin = language == Language.ENGLISH)

    /** 打っている途中で改行キーの動作だけを変えるアプリがあるので、それは別の欄とみなさない */
    fun isSameField(other: FieldPolicy) = copy(enter = other.enter) == other

    companion object {
        /** 読みの欄が EditorInfo.privateImeOptions で送ってくる目印 */
        const val READING = "app.kanae.ime.reading"

        val DEFAULT = FieldPolicy(isDirect = false, startsInLatin = false, suggestsWords = true)

        // android.text.InputType と同じ値。端末なしで試験できるよう、ここに写している
        private const val MASK_CLASS = 0x0000000f
        private const val MASK_VARIATION = 0x00000ff0
        private const val CLASS_TEXT = 0x1
        private const val CLASS_NUMBER = 0x2
        private const val CLASS_PHONE = 0x3
        private const val CLASS_DATETIME = 0x4
        private const val TEXT_URI = 0x10
        private const val TEXT_EMAIL = 0x20
        private const val TEXT_PASSWORD = 0x80
        private const val TEXT_VISIBLE_PASSWORD = 0x90
        private const val TEXT_WEB_EMAIL = 0xd0
        private const val TEXT_WEB_PASSWORD = 0xe0
        private const val TEXT_NO_SUGGESTIONS = 0x00080000

        // android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        private const val NO_LEARNING = 0x01000000
        // 複数行の欄で、改行キーを動作に使わないよう求めるもの
        private const val NO_ENTER_ACTION = 0x40000000
        private const val MASK_ACTION = 0x000000ff

        /** [privateOptions] は EditorInfo.privateImeOptions。目印をコンマで区切って並べたもの */
        fun of(inputType: Int, imeOptions: Int = 0, privateOptions: String? = null): FieldPolicy = ofType(inputType).copy(
            isPrivate = imeOptions and NO_LEARNING != 0, enter = enterOf(imeOptions),
            isReading = privateOptions?.split(",").orEmpty().any { it.trim() == READING },
        )

        /** EditorInfo.IME_ACTION_* の値 */
        private fun enterOf(imeOptions: Int): EnterKind =
            if (imeOptions and NO_ENTER_ACTION != 0) EnterKind.NEWLINE else when (imeOptions and MASK_ACTION) {
                2 -> EnterKind.GO
                3 -> EnterKind.SEARCH
                4 -> EnterKind.SEND
                5 -> EnterKind.NEXT
                6 -> EnterKind.DONE
                7 -> EnterKind.PREVIOUS
                else -> EnterKind.NEWLINE
            }

        private fun ofType(inputType: Int): FieldPolicy {
            val variation = inputType and MASK_VARIATION
            return when (inputType and MASK_CLASS) {
                CLASS_TEXT -> when (variation) {
                    TEXT_PASSWORD, TEXT_VISIBLE_PASSWORD, TEXT_WEB_PASSWORD -> DIRECT
                    TEXT_URI, TEXT_EMAIL, TEXT_WEB_EMAIL -> FieldPolicy(isDirect = false, startsInLatin = true)
                    else -> DEFAULT.copy(suggestsWords = inputType and TEXT_NO_SUGGESTIONS == 0)
                }
                // 数字の欄は暗証番号のこともある。変換は要らないので、まとめて直接入力にする
                CLASS_NUMBER, CLASS_DATETIME -> DIRECT.copy(keypad = Keypad.NUMBER)
                CLASS_PHONE -> DIRECT.copy(keypad = Keypad.PHONE)
                // TYPE_NULL。端末エミュレータなど、未確定文字列を扱えない欄
                else -> DIRECT
            }
        }

        private val DIRECT = FieldPolicy(isDirect = true, startsInLatin = true)
    }
}
