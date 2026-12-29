package app.kanae.ime

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.kanae.bridge.RomajiRule
import app.kanae.ui.LetterLayout
import app.kanae.ui.TypingSettings

/** 読み込む、書き出す、元に戻す。戻すものがなければ [remove] は null */
class TableActions(val import: () -> Unit, val export: () -> Unit, val remove: (() -> Unit)?)

/** 英字の並びと、英字の配列と、ローマ字の規則。配列は画面と外付けキーボードで別々に選べる。 */
@Composable
fun LayoutScreen(
    typing: TypingSettings,
    change: (TypingSettings) -> Unit,
    custom: LetterLayout?,
    letterActions: TableActions,
    rules: List<RomajiRule>,
    romajiActions: TableActions,
    /** 読み書きの結果 */
    message: String?,
    back: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val layouts = (LetterLayout.BUILTIN + listOfNotNull(custom)).map { it to it.name }
    fun chosen(layout: LetterLayout) = layouts.find { it.second == layout.name }?.first ?: layout
    Column(modifier) {
        PageTitle("配列とローマ字", back)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            ChoiceRow("画面のキーボード", layouts, chosen(typing.letters)) { change(typing.copy(letters = it)) }
            ChoiceRow("外付けキーボード", layouts, chosen(typing.hardLetters)) { change(typing.copy(hardLetters = it)) }
            Note("Ctrl+Cなどのショートカットの位置は変わりません。")
            SectionTitle("カスタム配列")
            Note("JSONファイルに対応。エクスポートしたファイルをひな形に使えます。")
            Buttons(letterActions, "削除")
            SectionTitle("ローマ字テーブル")
            PlainRow("使用中のテーブル", if (rules.isEmpty()) "標準" else "カスタム(${rules.size}件)")
            Note("Google 日本語入力のローマ字テーブルとJSONに対応。ファイルにない規則は標準のままです。")
            Buttons(romajiActions, "標準に戻す")
        }
        Result(message)
    }
}

@Composable
private fun Buttons(actions: TableActions, remove: String) {
    ButtonRow("インポート" to actions.import, "エクスポート" to actions.export)
    actions.remove?.let { ButtonRow(remove to it) }
}
