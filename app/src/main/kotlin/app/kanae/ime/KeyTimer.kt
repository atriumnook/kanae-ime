package app.kanae.ime

/** かかった時間を、最近の分だけ覚える。打った内容は持たない。 */
class KeyTimer {
    private val times = LongArray(KEEP)
    private var count = 0

    fun add(ms: Long) { times[count++ % KEEP] = ms }
    fun clear() { count = 0 }

    /** [median] は半分、[slow] は100回のうち95回がこの時間に収まるという値 */
    data class Summary(val count: Int, val median: Long, val slow: Long)

    fun summary(): Summary? {
        val sorted = times.copyOf(minOf(count, KEEP)).apply { sort() }
        if (sorted.isEmpty()) return null
        return Summary(sorted.size, sorted[sorted.size / 2], sorted[sorted.size * 95 / 100])
    }

    private companion object { const val KEEP = 200 }
}
