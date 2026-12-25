package app.kanae.ui

import kotlin.math.abs

/** 中央・左・上・右・下の順。割り当てのない方向は null。 */
data class FlickKey(
    val center: String,
    val left: String? = null,
    val up: String? = null,
    val right: String? = null,
    val down: String? = null,
) {
    operator fun get(direction: Direction?): String? = when (direction) {
        null -> center
        Direction.LEFT -> left
        Direction.UP -> up
        Direction.RIGHT -> right
        Direction.DOWN -> down
    }

    /** 割り当てのない方向へ払ったときは中央の文字にする */
    fun resolve(direction: Direction?): String = this[direction] ?: center

    fun uppercase() = FlickKey(center.uppercase(), left?.uppercase(), up?.uppercase(), right?.uppercase(), down?.uppercase())
}

/** 指の移動量からフリック方向を決める。しきい値未満ならタップ(null)。 */
fun flickDirection(dx: Float, dy: Float, threshold: Float): Direction? = when {
    maxOf(abs(dx), abs(dy)) < threshold -> null
    abs(dx) >= abs(dy) -> if (dx < 0) Direction.LEFT else Direction.RIGHT
    else -> if (dy < 0) Direction.UP else Direction.DOWN
}

/**
 * スペースキーの左右スワイプを、カーソルの移動量に変える。
 * 一度でも動いたら、指を離しても空白は入れない。
 */
class SpaceSwipe(private val step: Float) {
    private var consumed = 0
    var hasMoved = false
        private set

    /** 押した位置からの距離を渡すと、今回新たに動かす文字数を返す(左は負) */
    fun update(dx: Float): Int {
        val total = (dx / step).toInt()
        val delta = total - consumed
        consumed = total
        if (delta != 0) hasMoved = true
        return delta
    }
}

val KANA_KEYS: List<List<FlickKey>> = listOf(
    listOf(
        FlickKey("あ", "い", "う", "え", "お"),
        FlickKey("か", "き", "く", "け", "こ"),
        FlickKey("さ", "し", "す", "せ", "そ"),
    ),
    listOf(
        FlickKey("た", "ち", "つ", "て", "と"),
        FlickKey("な", "に", "ぬ", "ね", "の"),
        FlickKey("は", "ひ", "ふ", "へ", "ほ"),
    ),
    listOf(
        FlickKey("ま", "み", "む", "め", "も"),
        FlickKey("や", "「", "ゆ", "」", "よ"),
        FlickKey("ら", "り", "る", "れ", "ろ"),
    ),
)
val WA_KEY = FlickKey("わ", "を", "ん", "ー", "〜")
val PUNCTUATION_KEY = FlickKey("、", "。", "？", "！", "…")

/** 英字の12キー。下へ払うと、電話と同じ並びの数字になる。 */
val LATIN_KEYS: List<List<FlickKey>> = listOf(
    listOf(
        FlickKey("@", "#", "/", "_", "1"),
        FlickKey("a", "b", "c", down = "2"),
        FlickKey("d", "e", "f", down = "3"),
    ),
    listOf(
        FlickKey("g", "h", "i", down = "4"),
        FlickKey("j", "k", "l", down = "5"),
        FlickKey("m", "n", "o", down = "6"),
    ),
    listOf(
        FlickKey("p", "q", "r", "s", "7"),
        FlickKey("t", "u", "v", down = "8"),
        FlickKey("w", "x", "y", "z", "9"),
    ),
)
val LATIN_ZERO_KEY = FlickKey("-", "(", "'", ")", "0")
val LATIN_PUNCTUATION_KEY = FlickKey(".", ",", "?", "!", ":")
