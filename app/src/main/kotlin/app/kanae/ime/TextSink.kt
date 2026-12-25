package app.kanae.ime

import app.kanae.ui.Direction

/** 入力先のアプリへの出口。本番では InputConnection、試験では偽物を使う。 */
interface TextSink {
    fun commit(text: String)
    /** [focus] は選んでいる文節の範囲。目立たせて見せる */
    fun setComposing(text: String, focus: IntRange? = null)
    fun deleteBackward()
    /** カーソルの直前の、多くて [max] 文字。範囲を選んでいるときや、わからないときは null */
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
    fun moveCursor(direction: Direction)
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
