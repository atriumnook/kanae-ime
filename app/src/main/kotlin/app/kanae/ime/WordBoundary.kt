package app.kanae.ime

/**
 * 削除キーの左スワイプで一度に消す、[text] の末尾の長さ。
 *
 * 英数字は単語、日本語は文節に近いまとまりにする。ひらがなは送り仮名や助詞とみなし、前の漢字やカタカナまで一緒に消す。
 * 辞書を使わないので、ひらがなだけの文は分けられず、続いている分がまとめて消える。
 */
fun lastWordLength(text: String): Int {
    if (text.isEmpty()) return 0
    if (text.last() == '\n') return 1
    var end = text.trimEnd(' ', '\u3000').length
    if (end == 0 || text[end - 1] == '\n') return text.length - end
    fun skip(kind: Kind) {
        while (end > 0 && kindAt(text, end - 1) == kind) end--
    }
    when (val last = kindAt(text, end - 1)) {
        Kind.HIRAGANA -> {
            skip(last)
            if (end > 0) kindAt(text, end - 1).let { if (it.isWord) skip(it) }
        }
        Kind.OTHER -> end = lastBoundary(text.substring(0, end))
        else -> skip(last)
    }
    return text.length - end
}

private enum class Kind(val isWord: Boolean) { HIRAGANA(true), KATAKANA(true), KANJI(true), LATIN(true), OTHER(false) }

private fun kindAt(text: String, index: Int): Kind = when (val c = text[index]) {
    'ー' -> if (index > 0 && text[index - 1] in 'ぁ'..'ゖ') Kind.HIRAGANA else Kind.KATAKANA
    in 'ぁ'..'ゖ' -> Kind.HIRAGANA
    in 'ァ'..'ヺ', in 'ｦ'..'ﾟ' -> Kind.KATAKANA
    in '一'..'鿿', in '㐀'..'䶿', '々', '〆', 'ヶ' -> Kind.KANJI
    '_', '\'' -> Kind.LATIN
    else -> if (c.isLetterOrDigit()) Kind.LATIN else Kind.OTHER
}

/** 絵文字は、肌の色や結合文字でつながっている分までで1つ。[java.text.BreakIterator] は、JDK 19 までつながりを見ない */
private fun lastBoundary(text: String): Int = GRAPHEME.findAll(text).last().range.first

private val GRAPHEME = Regex("\\X")
