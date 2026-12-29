package app.kanae.ime

import org.junit.Assert.assertEquals
import org.junit.Test

class WordBoundaryTest {
    private fun check(vararg cases: Pair<String, String>) {
        for ((text, last) in cases) assertEquals(text, last, text.takeLast(lastWordLength(text)))
    }

    @Test fun `日本語は、送り仮名や助詞を前の語と一緒に消す`() = check(
        "今日は学校に" to "学校に", "本を読んだ" to "読んだ", "コーヒーを" to "コーヒーを", "Kotlinで" to "Kotlinで",
        "東京都" to "東京都", "らーめん" to "らーめん", "日々" to "日々", "データ" to "データ",
    )

    @Test fun `英数字は単語ごと、後ろの空白も一緒に消す`() = check(
        "hello world" to "world", "hello world  " to "world  ", "don't" to "don't", "v2.10" to "10", "   " to "   ",
    )

    @Test fun `記号と絵文字は1つずつ、改行はそれだけ消す`() = check(
        "です。" to "。", "ab!?" to "?", "😀😀" to "😀", "a\n" to "\n", "a\n  " to "  ", "" to "",
    )

    @Test fun `文字の途中で切らない`() = check("a👍🏽" to "👍🏽", "a👨‍👩‍👧" to "👨‍👩‍👧", "a❤️" to "❤️", "🇯🇵" to "🇯🇵", "1️⃣" to "1️⃣")
}
