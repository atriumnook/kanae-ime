package app.kanae.ui

const val TABLET_MIN_WIDTH_DP = 600

fun isTablet(smallestScreenWidthDp: Int): Boolean = smallestScreenWidthDp >= TABLET_MIN_WIDTH_DP

/**
 * 端末と向きから配列を決める。
 * [split] は利用者が切り替えたときの値。null なら横画面で分割、縦画面でフルにする。
 * [qwerty] はスマートフォンで12キーの代わりに QWERTY を使うか。タブレットでは常に QWERTY なので見ない。
 */
fun chooseLayout(
    tablet: Boolean,
    landscape: Boolean,
    japanese: Boolean,
    split: Boolean?,
    qwerty: Boolean = false,
): KeyboardLayout = when {
    !tablet -> when {
        qwerty -> KeyboardLayout.FULL_QWERTY
        japanese -> KeyboardLayout.FLICK_KANA
        else -> KeyboardLayout.FLICK_LATIN
    }
    split ?: landscape -> KeyboardLayout.SPLIT_QWERTY
    else -> KeyboardLayout.FULL_QWERTY
}
