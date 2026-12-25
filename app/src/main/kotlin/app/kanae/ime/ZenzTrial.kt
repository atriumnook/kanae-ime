package app.kanae.ime

import app.kanae.bridge.Draft
import app.kanae.bridge.InputEngine

/** 決まった文で、Mozc だけのときと、Zenz で選び直したときを比べる */
data class ZenzExample(val context: String, val reading: String) {
    companion object {
        /** 1行に「前の文、読み」をタブで区切ったもの */
        fun parse(tsv: String) = tsv.lines().filter { '\t' in it }.map { ZenzExample(it.substringBefore('\t'), it.substringAfter('\t')) }
    }
}

/** [before] は Mozc だけのとき */
data class ZenzResult(val context: String, val before: String, val after: String, val ms: Long)

class ZenzTrial(private val engine: InputEngine) {
    /** 文を1つ変換する。直すものがなければ、写しは null */
    fun convert(example: ZenzExample): Pair<String, Draft?> {
        engine.reset()
        example.reading.forEach { engine.inputKana(it.toString()) }
        val converted = engine.nextCandidate().composing to engine.draft()
        engine.reset()
        return converted
    }
}

/** 小さい方から [percent]% のところの時間 */
fun List<ZenzResult>.msWithin(percent: Int): Long = map { it.ms }.sorted().let { it[(it.size - 1) * percent / 100] }
