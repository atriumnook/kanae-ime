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

/** 済んだ文から順に [results] に入る */
data class TrialState(val results: List<ZenzResult> = emptyList(), val isRunning: Boolean = false, val isFailed: Boolean = false)

/**
 * 文を1つずつ変換しては選び直す。[engine] はキーボードと同じものなので、打ち始めたら [stop] を呼ぶ。
 * [refine] は裏で選び直し、画面のスレッドで表記とかかった時間を返す。Zenz を使えなければ null。
 */
class ZenzTrial(
    private val engine: InputEngine,
    private val refine: (Draft, context: String, done: (Pair<String, Long>?) -> Unit) -> Unit,
) {
    private var running: Draft? = null
    private var onChange: (TrialState) -> Unit = {}
    private var state = TrialState()
        set(value) { field = value; onChange(value) }

    fun start(examples: List<ZenzExample>, onChange: (TrialState) -> Unit) {
        stop()
        this.onChange = onChange
        state = TrialState(isRunning = true)
        next(examples)
    }

    fun stop() {
        running?.stop()
        running = null
        if (state.isRunning) state = state.copy(isRunning = false)
    }

    private fun next(examples: List<ZenzExample>) {
        val example = examples.firstOrNull() ?: return stop()
        engine.reset()
        example.reading.forEach { engine.inputKana(it.toString()) }
        val before = engine.nextCandidate().composing
        val draft = engine.draft()
        engine.reset()

        fun show(after: String, ms: Long) {
            state = state.copy(results = state.results + ZenzResult(example.context, before, after, ms))
            next(examples.drop(1))
        }
        if (draft == null) return show(before, 0)
        running = draft
        refine(draft, example.context) { answer ->
            // 止めたあとの答えは捨てる
            if (running !== draft) return@refine
            running = null
            if (answer == null) state = state.copy(isRunning = false, isFailed = true) else show(answer.first, answer.second)
        }
    }
}

/** 小さい方から [percent]% のところの時間 */
fun List<ZenzResult>.msWithin(percent: Int): Long = map { it.ms }.sorted().let { it[(it.size - 1) * percent / 100] }
