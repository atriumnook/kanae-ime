package app.kanae.ui

const val TABLET_MIN_WIDTH_DP = 600

fun isTablet(smallestScreenWidthDp: Int): Boolean = smallestScreenWidthDp >= TABLET_MIN_WIDTH_DP

/** 12キーの代わりに QWERTY を使うか。言語ごとに選ぶ */
data class QwertyChoice(val japanese: Boolean = false, val latin: Boolean = false) {
    operator fun get(isJapanese: Boolean) = if (isJapanese) japanese else latin
    fun with(isJapanese: Boolean, qwerty: Boolean) = if (isJapanese) copy(japanese = qwerty) else copy(latin = qwerty)
}

/** タブレットの QWERTY を左右に分けるとき */
enum class SplitMode {
    LANDSCAPE, ALWAYS, NEVER;

    fun splits(landscape: Boolean) = this == ALWAYS || this == LANDSCAPE && landscape

    /** いまの向きだけを切り替える。縦だけで分けることはできないので、横で切ると縦でも分けなくなる */
    fun toggled(landscape: Boolean) = when {
        landscape -> if (splits(true)) NEVER else LANDSCAPE
        else -> if (splits(false)) LANDSCAPE else ALWAYS
    }
}

/** 端末と向き、選んだ種類から配列を決める。[split] はタブレットだけに効く。 */
fun chooseLayout(tablet: Boolean, landscape: Boolean, japanese: Boolean, split: SplitMode, qwerty: Boolean): KeyboardLayout = when {
    !qwerty -> if (japanese) KeyboardLayout.FLICK_KANA else KeyboardLayout.FLICK_LATIN
    tablet && split.splits(landscape) -> KeyboardLayout.SPLIT_QWERTY
    tablet && landscape -> KeyboardLayout.WIDE_QWERTY
    else -> KeyboardLayout.FULL_QWERTY
}
