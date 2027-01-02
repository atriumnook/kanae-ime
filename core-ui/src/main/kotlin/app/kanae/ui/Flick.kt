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

    /** ケータイ打ちで、続けて押したときに替わる順 */
    fun cycle(): List<String> = CYCLES[center] ?: listOfNotNull(center, left, up, right, down)

    fun uppercase() = FlickKey(center.uppercase(), left?.uppercase(), up?.uppercase(), right?.uppercase(), down?.uppercase())
}

/** フリックにない小さい字も出す。「や」の左右の括弧は飛ばす */
private val CYCLES = mapOf(
    "あ" to "あいうえおぁぃぅぇぉ", "た" to "たちつてとっ", "や" to "やゆよゃゅょ", "わ" to "わをんーゎ〜",
).mapValues { (_, kana) -> kana.map(Char::toString) }

/** 濁点か小文字にした字。なければ元の字 */
internal fun marked(kana: String): String = MARKS[kana] ?: kana

private val MARKS = "あぁいぃうぅえぇおぉかがきぎくぐけげこごさざしじすずせぜそぞただちぢつってでとどはばひびふぶへべほぼやゃゆゅよょわゎ"
    .chunked(2).associate { it.take(1) to it.drop(1) }

/**
 * 指の動きから、入る字を決める。
 * [marks] なら、払ってから元へ戻すと中央の字を、払ってから直角に曲げると払った字を、濁点か小文字にする。
 */
internal class FlickTrace(private val threshold: Float, private val marks: Boolean) {
    private var direction: Direction? = null
    /** 払った向きへ、いちばん遠くまで進んだ距離 */
    private var peak = 0f
    /** まっすぐ払っていた間の位置。払った向きと、それに直角な向き */
    private val straight = mutableListOf<Pair<Float, Float>>()

    fun text(key: FlickKey, dx: Float, dy: Float): String {
        val now = flickDirection(dx, dy, threshold)
        val first = direction ?: now?.also { direction = it } ?: return key.center
        val along = when (first) { Direction.LEFT -> -dx; Direction.RIGHT -> dx; Direction.UP -> -dy; Direction.DOWN -> dy }
        val across = if (first == Direction.LEFT || first == Direction.RIGHT) dy else dx
        peak = maxOf(peak, along)
        // 離すときに指が少し戻って、しきい値を割っても、払ったことにする
        val settled = now ?: first.takeIf { along > peak * 0.5f }
        // タップの指が少しぶれて戻っただけなら、濁らせない
        if (!marks || peak < threshold * 1.5f) return key.resolve(settled)
        // 押した所まできっちり戻さなくても、戻したとみなす。行き過ぎてもよい
        if (along <= maxOf(threshold * 0.5f, peak * 0.4f) && abs(across) <= maxOf(threshold, peak * 0.6f)) return marked(key.center)
        if (isBent(along, across)) return marked(key.resolve(first))
        if (along >= threshold && abs(across) <= along * 0.5f) straight += along to across
        return key.resolve(now ?: first)
    }

    /** まっすぐ払っていた所のどこかから、ほぼ直角に曲がった。斜めや弓なりに払っただけなら false */
    private fun isBent(along: Float, across: Float) = straight.any { (a, c) ->
        val turned = abs(across - c)
        turned >= threshold * 1.3f && abs(along - a) <= turned * 0.5f
    }
}

/** 同じキーを続けて押したかを見て、次に出す字を決める。 */
class MultiTap(private val nowMs: () -> Long = { System.nanoTime() / 1_000_000 }) {
    private var key: FlickKey? = null
    private var count = 0
    private var tappedAtMs = 0L

    /** 直前の字と入れ替える字。新しく打つのなら null */
    fun tap(key: FlickKey): String? {
        val now = nowMs()
        val again = key == this.key && now - tappedAtMs <= TIMEOUT_MS
        this.key = key
        tappedAtMs = now
        count = if (again) count + 1 else 0
        return if (again) key.cycle().let { it[count % it.size] } else null
    }

    /** ほかのキーを押した。次は新しい字になる */
    fun stop() { key = null }

    private companion object { const val TIMEOUT_MS = 1_000L }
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

/** 四辺に字を出さないときの、キーの字。仮名と数字は中央の字だけ。英字と記号は、それだけでは何が入るかわからないので続けて書く */
internal fun FlickKey.loneLabel(): String = when {
    this == PUNCTUATION_KEY -> "、。?!"
    center.single() in 'ぁ'..'ん' || center.single() in "0123456789*#" -> center
    else -> listOfNotNull(center, left, up, right).joinToString("")
}

/** 数字の12キー。日本語や英字の12キーから切り替えて使い、フリックで記号を打つ。 */
val NUMBER_KEYS: List<List<FlickKey>> = listOf(
    listOf(
        FlickKey("1", "☆", "♪", "→", "※"),
        FlickKey("2", "¥", "$", "€"),
        FlickKey("3", "%", "°", "#"),
    ),
    listOf(
        FlickKey("4", "○", "*", "・"),
        FlickKey("5", "+", "×", "÷"),
        FlickKey("6", "<", "=", ">"),
    ),
    listOf(
        FlickKey("7", "「", "」", ":", ";"),
        FlickKey("8", "〒", "々", "〆"),
        FlickKey("9", "^", "|", "\\"),
    ),
    listOf(
        FlickKey("(", ")", "[", "]", "&"),
        FlickKey("0", "〜", "…"),
        FlickKey(".", ",", "-", "/", "@"),
    ),
)

/** パスワード欄などの数字の12キー。「〒」などの代わりに、英字の12キーにない記号を置き、ASCII の記号を全部打てるようにする。両方にあるものは場所を変えない。 */
val ASCII_NUMBER_KEYS: List<List<FlickKey>> = listOf(
    listOf(
        FlickKey("1", "`", "\"", "~"),
        FlickKey("2", "{", "$", "}"),
        FlickKey("3", "%", right = "#"),
    ),
    listOf(
        FlickKey("4", up = "*"),
        FlickKey("5", "+"),
        FlickKey("6", "<", "=", ">"),
    ),
    listOf(
        FlickKey("7", right = ":", down = ";"),
        FlickKey("8"),
        FlickKey("9", "^", "|", "\\"),
    ),
    listOf(
        FlickKey("(", ")", "[", "]", "&"),
        FlickKey("0"),
        FlickKey(".", ",", "-", "/", "@"),
    ),
)

/** 数字だけを受け取る欄のテンキー。欄が受け取らない字は置かない。 */
fun keypadKeys(keypad: Keypad): List<List<FlickKey>> {
    val digits = "123456789".map { FlickKey(it.toString()) }.chunked(3)
    return digits + listOf(
        when (keypad) {
            Keypad.NUMBER -> listOf(FlickKey("-", "+"), FlickKey("0"), FlickKey(".", ",", ":", "/"))
            Keypad.PHONE -> listOf(FlickKey("*", "(", "-", ")"), FlickKey("0", up = "+"), FlickKey("#", ",", "/", ";"))
        },
    )
}
