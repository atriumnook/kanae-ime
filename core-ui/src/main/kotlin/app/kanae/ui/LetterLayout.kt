package app.kanae.ui

/**
 * 英字の並び。[rows] は、QWERTY の「qwertyuiop」「asdfghjkl;」「zxcvbnm,./」の位置に置く文字。
 * ローマ字の規則とは別に選ぶ。
 */
data class LetterLayout(val name: String, val rows: List<String>) {
    /** 画面に並べる分。記号は下の段などにあるので、列の位置を保つのに要るものだけを残す */
    internal val onScreen: List<String> = rows.mapIndexed { i, row ->
        if (i == 2) row.filter { it in 'a'..'z' } else row.trimEnd { it !in 'a'..'z' }
    }

    /** QWERTY のキーボードで [typed] の刻印があるキーの文字 */
    fun at(typed: Char): Char? {
        QWERTY.rows.forEachIndexed { i, row -> row.indexOf(typed).let { if (it >= 0) return rows[i][it] } }
        return null
    }

    companion object {
        val QWERTY = LetterLayout("QWERTY", listOf("qwertyuiop", "asdfghjkl;", "zxcvbnm,./"))
        val BUILTIN = listOf(
            QWERTY,
            LetterLayout("大西配列", listOf("qlu,.fwryp", "eiao-ktnsh", "zxcv;gdmjb")),
            LetterLayout("Dvorak", listOf("',.pyfgcrl", "aoeuidhtns", ";qjkxbmwvz")),
            LetterLayout("Colemak", listOf("qwfpgjluy;", "arstdhneio", "zxcvbkm,./")),
            LetterLayout("Colemak-DH", listOf("qwfpbjluy;", "arstgmneio", "zxcdvkh,./")),
            LetterLayout("Workman", listOf("qdrwbjfup;", "ashtgyneoi", "zxmcvkl,./")),
        )

        /** 記号と数字の、シフトで出る字 */
        private const val PLAIN = ",.-;'/[]`1234567890"
        private const val SHIFTED = "<>_:\"?{}~!@#$%^&*()"

        fun shifted(c: Char): Char = PLAIN.indexOf(c).let { if (it >= 0) SHIFTED[it] else c.uppercaseChar() }
    }
}
