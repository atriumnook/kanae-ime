package app.kanae.ime

/**
 * 入力欄ごとの扱い。
 *
 * [isDirect] の欄では打った文字をそのまま送り、変換エンジンに一切渡さない。
 * 候補・予測・学習・クリップボードの表示はどれもエンジンか候補バーを通るので、これで全部止まる。
 * [isPrivate] の欄では変換はするが、学習の記録も利用もしない(ブラウザのシークレットタブなど)。
 */
data class FieldPolicy(val isDirect: Boolean, val startsInLatin: Boolean, val isPrivate: Boolean = false) {
    companion object {
        val DEFAULT = FieldPolicy(isDirect = false, startsInLatin = false)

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

        // android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        private const val NO_LEARNING = 0x01000000

        fun of(inputType: Int, imeOptions: Int = 0): FieldPolicy =
            ofType(inputType).copy(isPrivate = imeOptions and NO_LEARNING != 0)

        private fun ofType(inputType: Int): FieldPolicy {
            val variation = inputType and MASK_VARIATION
            return when (inputType and MASK_CLASS) {
                CLASS_TEXT -> when (variation) {
                    TEXT_PASSWORD, TEXT_VISIBLE_PASSWORD, TEXT_WEB_PASSWORD -> DIRECT
                    TEXT_URI, TEXT_EMAIL, TEXT_WEB_EMAIL -> FieldPolicy(isDirect = false, startsInLatin = true)
                    else -> DEFAULT
                }
                // 数字の欄は暗証番号のこともある。変換は要らないので、まとめて直接入力にする
                CLASS_NUMBER, CLASS_PHONE, CLASS_DATETIME -> DIRECT
                // TYPE_NULL。端末エミュレータなど、未確定文字列を扱えない欄
                else -> DIRECT
            }
        }

        private val DIRECT = FieldPolicy(isDirect = true, startsInLatin = true)
    }
}
