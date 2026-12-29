package app.kanae.ime

/** コピーした文の履歴。メモリーの中だけに置き、古いものから忘れる。 */
class ClipHistory(private val nowMs: () -> Long) {
    private class Clip(val text: String, val atMs: Long)

    private var clips = emptyList<Clip>()

    /** 覚えておく時間。短くすると、過ぎた分はすぐ忘れる */
    var keepHours = 1

    /** 新しいものが先 */
    val texts: List<String>
        get() {
            val now = nowMs()
            clips = clips.filter { now - it.atMs < keepHours * HOUR_MS }
            return clips.map { it.text }
        }

    fun add(text: String) {
        if (text.isBlank() || text.length > MAX_CHARS) return
        clips = (listOf(Clip(text, nowMs())) + clips.filter { it.text != text }).take(MAX_CLIPS)
    }

    fun remove(text: String) { clips = clips.filter { it.text != text } }

    fun clear() { clips = emptyList() }

    private companion object {
        const val HOUR_MS = 60 * 60 * 1000L
        const val MAX_CLIPS = 20
        const val MAX_CHARS = 10_000
    }
}
