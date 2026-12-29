package app.kanae.ui

/** 読み上げでしか使えない操作。滑らせたり押し続けたりする代わりに、メニューから選ぶ */
internal class SpokenAction(val name: String, val run: () -> Unit)

private val NAMES = mapOf(
    "、" to "読点", "。" to "句点", "「" to "かぎかっこ", "」" to "かぎかっこ閉じ", "ー" to "長音", "〜" to "波線", "…" to "三点リーダー",
    "？" to "疑問符", "！" to "感嘆符", "・" to "中黒", " " to "空白",
)
private const val SMALL = "ぁぃぅぇぉっゃゅょゎ"
private const val LARGE = "あいうえおつやゆよわ"

/** 読み上げで黙るか、ほかの字と聞き分けられない文字の名前 */
internal fun spoken(text: String): String =
    NAMES[text] ?: text.singleOrNull()?.let { SMALL.indexOf(it) }?.takeIf { it >= 0 }?.let { "小さい${LARGE[it]}" } ?: text

/** フリックで出る文字を、左、上、右、下の順に */
internal fun FlickKey.spokenActions(onText: (String) -> Unit): List<SpokenAction> =
    listOfNotNull(left, up, right, down).map { SpokenAction(spoken(it)) { onText(it) } }
