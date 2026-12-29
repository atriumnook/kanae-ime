package app.kanae.ime

import app.kanae.bridge.Draft
import app.kanae.ui.Direction

/** 入力先のアプリへの出口。本番では InputConnection、試験では偽物を使う。 */
interface TextSink {
    fun commit(text: String)
    /** [focus] は選んでいる文節の範囲。目立たせて見せる。[caret] は [text] の途中に置くカーソルの位置で、null なら末尾 */
    fun setComposing(text: String, focus: IntRange? = null, caret: Int? = null)
    /**
     * 未確定の文字が入力先に残っていれば、そのまま確定する。
     *
     * Compose の入力欄は、確定した直後に矢印キーを受け取ると、その文字を未確定に戻すことがある。
     * 残したまま次を送ると、それを上書きして消してしまう。
     */
    fun finishComposing()
    fun deleteBackward()
    /** カーソルの直前の、多くて [max] 文字。未確定の文字も含む。範囲を選んでいるときや、わからないときは null */
    fun textBefore(max: Int): String?
    /** カーソルの直後の1文字。なければ null */
    fun charAfter(): Char?
    /** 選んでいる範囲の文字。なければ空 */
    fun selectedText(): String
    fun deleteBefore(length: Int)
    /** 文頭など、入力先が大文字を求めている場所か */
    fun wantsCapital(): Boolean
    /** カーソルの直前が [text] か。わからなければ false */
    fun endsWith(text: String): Boolean
    /** [staysInField] なら、欄の端では何もしない */
    fun moveCursor(direction: Direction, staysInField: Boolean = false)
    fun pressTab()
    /** 検索や送信などの動作。なければ改行 */
    fun performEnter()
    /** [block] の変更を、入力先に1回の変更として見せる */
    fun batch(block: () -> Unit)
}

/** 少し待ってから1回だけ動かす。前に頼んだものがあれば取り消して置き換える。 */
interface Delay {
    fun start(ms: Long, block: () -> Unit)
    fun cancel()
}

/** 文脈に合う表記を裏で選び直し、終わったら画面のスレッドで知らせる。前に頼んだものがあれば取り消して置き換える。 */
interface Corrector {
    /** [context] は、呼ばれたときに使えるなら読む。いまは使えなければ false を返し、何もしない */
    fun start(draft: Draft, limitMs: Int, context: () -> String, done: (List<String>) -> Unit): Boolean
    fun cancel()

    object None : Corrector {
        override fun start(draft: Draft, limitMs: Int, context: () -> String, done: (List<String>) -> Unit) = false
        override fun cancel() = Unit
    }
}
