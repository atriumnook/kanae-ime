package app.kanae.bridge

import app.kanae.bridge.ffi.TableException
import app.kanae.bridge.ffi.letterLayoutToJson
import app.kanae.bridge.ffi.parseLetterLayout
import app.kanae.bridge.ffi.parseRomajiRules
import app.kanae.bridge.ffi.romajiRulesToJson
import app.kanae.bridge.ffi.LetterLayout as FfiLetterLayout
import app.kanae.bridge.ffi.RomajiRule as FfiRomajiRule

/** [keys] を打つと [kana] になり、[rest] は打ちかけとして残る。どちらも空なら、組み込みの規則を消す */
data class RomajiRule(val keys: String, val kana: String, val rest: String = "")

/** QWERTY の「qwertyuiop」「asdfghjkl;」「zxcvbnm,./」の位置に置く文字 */
data class LetterTable(val name: String, val rows: List<String>)

/** [line] は1から数えた行。ファイル全体が読めないときは 0 */
class BadTableException(val line: Int) : Exception()

/** ローマ字の規則と英字の並びの、ファイルの形 */
object Tables {
    /** JSON か、「打つ文字、かな、残り」をタブで区切った表を読む */
    fun parseRomaji(text: String): List<RomajiRule> = checked { parseRomajiRules(text) }.map { RomajiRule(it.keys, it.kana, it.rest) }
    fun romajiJson(rules: List<RomajiRule>): String = romajiRulesToJson(rules.map { it.toFfi() })

    fun parseLetters(json: String): LetterTable = checked { parseLetterLayout(json) }.let { LetterTable(it.name, it.rows) }
    fun lettersJson(table: LetterTable): String = letterLayoutToJson(FfiLetterLayout(table.name, table.rows))

    private fun <T> checked(read: () -> T): T = try {
        read()
    } catch (e: TableException) {
        throw BadTableException((e as? TableException.Invalid)?.line?.toInt() ?: 0)
    }
}

internal fun RomajiRule.toFfi() = FfiRomajiRule(keys, kana, rest)
