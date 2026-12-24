package app.kanae.ime

import app.kanae.ui.Direction

/** 入力先のアプリへの出口。本番では InputConnection、試験では偽物を使う。 */
interface TextSink {
    fun commit(text: String)
    fun setComposing(text: String)
    fun deleteBackward()
    fun moveCursor(direction: Direction)
    /** 検索や送信などの動作。なければ改行 */
    fun performEnter()
    /** [block] の変更を、入力先に1回の変更として見せる */
    fun batch(block: () -> Unit)
}
