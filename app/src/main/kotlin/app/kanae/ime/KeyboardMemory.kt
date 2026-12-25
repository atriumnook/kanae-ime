package app.kanae.ime

import app.kanae.bridge.Phrase
import app.kanae.bridge.Pin
import app.kanae.ui.SplitCenter

/** キーボードを閉じても覚えておくこと。本番では端末の設定、試験では変数に置く。 */
interface KeyboardMemory {
    var qwerty: QwertyChoice
    /** 絵文字・顔文字・記号の一覧から最近選んだもの。新しいものが先 */
    var recentSymbols: List<String>
    /** 変えると、変換エンジンにも伝わる */
    var phrases: List<Phrase>
    /** 先頭に固定した候補 */
    var pins: List<Pin>

    var splitCenter: SplitCenter

    class Volatile : KeyboardMemory {
        override var qwerty = QwertyChoice()
        override var recentSymbols = emptyList<String>()
        override var phrases = emptyList<Phrase>()
        override var pins = emptyList<Pin>()
        override var splitCenter = SplitCenter.ARROWS
    }
}

/** スマートフォンで、12キーの代わりに QWERTY を使うか。言語ごとに覚える。 */
data class QwertyChoice(val japanese: Boolean = false, val latin: Boolean = false)
