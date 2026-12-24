package app.kanae.ui

const val TABLET_MIN_WIDTH_DP = 600

fun isTablet(smallestScreenWidthDp: Int): Boolean = smallestScreenWidthDp >= TABLET_MIN_WIDTH_DP

/**
 * 端末と向きから配列を決める。
 * [split] は利用者が切り替えたときの値。null なら横画面で分割、縦画面でフルにする。
 */
fun chooseLayout(tablet: Boolean, landscape: Boolean, japanese: Boolean, split: Boolean?): KeyboardLayout = when {
    !tablet -> if (japanese) KeyboardLayout.FLICK_KANA else KeyboardLayout.FULL_QWERTY
    split ?: landscape -> KeyboardLayout.SPLIT_QWERTY
    else -> KeyboardLayout.FULL_QWERTY
}
