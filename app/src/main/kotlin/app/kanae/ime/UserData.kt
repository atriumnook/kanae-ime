package app.kanae.ime

import app.kanae.bridge.Phrase
import app.kanae.bridge.Pin
import app.kanae.bridge.UserWord

/** 自分で登録したもの。端末への保存と、書き出し・読み込みに同じ形を使う。 */
data class UserData(
    val words: List<UserWord> = emptyList(),
    val phrases: List<Phrase> = emptyList(),
    /** 先頭に固定した候補 */
    val pins: List<Pin> = emptyList(),
) {
    /** 同じものは増やさずに足す */
    operator fun plus(other: UserData) = 
        UserData((words + other.words).distinct(), (phrases + other.phrases).distinct(), (pins + other.pins).distinct())

    val size get() = words.size + phrases.size + pins.size
}

/**
 * 「読み、語、品詞」をタブで区切った、1行に1語の文字列。Google 日本語入力や Mozc の書き出しと同じ形なので、互いに読める。
 * 定型文は品詞を「定型文」とし、改行などを `\\n` のように書く。先頭に固定した候補は「固定」とする。
 * [settings] は、ほかのアプリからはコメントに見える行に置く。
 */
class UserDataFile(val data: UserData, val settings: Map<String, String> = emptyMap(), val skippedLines: Int = 0) {
    fun encode(): String = buildString {
        for ((key, value) in settings) append(SETTING).append('\t').append(key).append('\t').append(escape(value)).append('\n')
        for (w in data.words) append(w.reading).append('\t').append(w.surface).append('\t').append(w.pos).append('\n')
        for (p in data.phrases) append(p.reading).append('\t').append(escape(p.text)).append('\t').append(PHRASE).append('\n')
        for (p in data.pins) append(p.reading).append('\t').append(p.text).append('\t').append(PIN).append('\n')
    }

    companion object {
        private const val SETTING = "#kanae"
        private const val PHRASE = "定型文"
        private const val PIN = "固定"

        /** 読めない行は飛ばして数える */
        fun parse(text: String): UserDataFile {
            val words = mutableListOf<UserWord>()
            val phrases = mutableListOf<Phrase>()
            val pins = mutableListOf<Pin>()
            val settings = mutableMapOf<String, String>()
            var skipped = 0
            for (line in text.lineSequence()) {
                val fields = line.split('\t')
                when {
                    line.isBlank() -> Unit
                    fields[0] == SETTING -> if (fields.size == 3) settings[fields[1]] = unescape(fields[2]) else skipped++
                    // 「!」は Microsoft IME の書き出しの見出し
                    line.startsWith('#') || line.startsWith('!') -> Unit
                    fields.size < 2 || fields[1].isEmpty() -> skipped++
                    fields.getOrNull(2) == PHRASE -> phrases += Phrase(unescape(fields[1]), fields[0])
                    fields[0].isBlank() -> skipped++
                    fields.getOrNull(2) == PIN -> pins += Pin(fields[0], fields[1])
                    else -> words += UserWord(fields[0], fields[1], fields.getOrNull(2)?.ifBlank { null } ?: UserWord("", "").pos)
                }
            }
            return UserDataFile(UserData(words.distinct(), phrases.distinct(), pins.distinct()), settings, skipped)
        }

        /** Windows のアプリの書き出しは UTF-16 のことがある */
        fun decode(bytes: ByteArray): String {
            fun starts(vararg head: Int) = bytes.size >= head.size && head.indices.all { bytes[it] == head[it].toByte() }
            return when {
                starts(0xFF, 0xFE) -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
                starts(0xFE, 0xFF) -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
                starts(0xEF, 0xBB, 0xBF) -> String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
                else -> String(bytes, Charsets.UTF_8)
            }
        }

        private fun escape(text: String) = text.replace("\\", "\\\\").replace("\r", "").replace("\n", "\\n").replace("\t", "\\t")

        private fun unescape(text: String) = Regex("""\\(.)""").replace(text) {
            when (val c = it.groupValues[1]) { "n" -> "\n"; "t" -> "\t"; else -> c }
        }
    }
}
