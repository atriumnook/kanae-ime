package app.kanae.ime

/** かかった時間を、最近の分だけ覚える。打った内容は持たない。 */
class KeyTimer(private val keep: Int = KEEP) {
    private val times = LongArray(keep)
    private var count = 0

    fun add(ms: Long) { times[count++ % keep] = ms }
    fun clear() { count = 0 }

    /** [median] は半分、[slow] は100回のうち95回がこの時間に収まるという、一番小さい値 */
    data class Summary(val count: Int, val median: Long, val slow: Long)

    fun summary(): Summary? {
        val sorted = times.copyOf(minOf(count, keep)).apply { sort() }
        if (sorted.isEmpty()) return null
        fun within(percent: Int) = sorted[(sorted.size * percent + 99) / 100 - 1]
        return Summary(sorted.size, within(50), within(95))
    }

    private companion object {
        /** 5分続けて打った分より多い */
        const val KEEP = 5_000
    }
}
