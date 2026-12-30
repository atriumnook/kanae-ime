package app.kanae.ime

import app.kanae.ui.Direction

/**
 * カーソルを1つずつ動かす。前の1つが欄に反映されたと知らされてから、次を送る。
 *
 * Compose の入力欄は、画面を描き直すまで、届いた矢印キーを全部同じ位置から数える。
 * 続けて送ると、素早く滑らせたときに、動く数が指より少なくなる。
 * [send] は、動かす必要がなければ何も送らずに false を返す。
 */
class CursorSteps(private val delay: Delay, private val send: (Direction, Boolean) -> Boolean) {
    private val waiting = ArrayDeque<Pair<Direction, Boolean>>()
    private var isMoving = false
    /** 知らせてこない欄では、待たずに送る */
    private var reports = true

    val isIdle get() = !isMoving && waiting.isEmpty()

    fun move(direction: Direction, staysInField: Boolean) {
        waiting += direction to staysInField
        if (!isMoving) next()
    }

    /** カーソルの位置が変わったと、欄から知らされた */
    fun onMoved() {
        reports = true
        if (isMoving) next()
    }

    /** 残りをすぐに送る。続けて文字を入れるときなど、順番を入れ替えられないとき */
    fun finish() {
        delay.cancel()
        isMoving = false
        while (waiting.isNotEmpty()) sendFirst()
    }

    /** 別の欄に移った。残りは捨てる */
    fun reset() {
        waiting.clear()
        finish()
        reports = true
    }

    private fun next() {
        delay.cancel()
        isMoving = false
        while (waiting.isNotEmpty()) {
            if (!sendFirst() || !reports) continue
            isMoving = true
            delay.start(WAIT_MS) {
                reports = false
                next()
            }
            return
        }
    }

    private fun sendFirst(): Boolean {
        val (direction, staysInField) = waiting.removeFirst()
        return send(direction, staysInField)
    }

    private companion object {
        const val WAIT_MS = 200L
    }
}
