package app.kanae.ime

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import app.kanae.bridge.RomajiRule
import app.kanae.ui.LetterLayout
import app.kanae.ui.TypingSettings

/** 読み込む、書き出す、元に戻す。書き出すものや戻すものがなければ、あとの2つは null */
class TableActions(val import: () -> Unit, val export: (() -> Unit)?, val remove: (() -> Unit)?)

/** 英字の並びと、ローマ字の規則。並びは画面と外付けキーボードで別々に選べる。 */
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
    modifier: Modifier = Modifier,
) {
    val layouts = LetterLayout.BUILTIN + listOfNotNull(custom)
    Column(modifier.verticalScroll(rememberScrollState()).padding(24.dp), Arrangement.spacedBy(12.dp)) {
        Text("英字の並びとローマ字", style = MaterialTheme.typography.headlineMedium)
        message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        Text("画面のQWERTY", style = MaterialTheme.typography.titleLarge)
        Choice(layouts, typing.letters) { change(typing.copy(letters = it)) }
        Text("外付けキーボード", style = MaterialTheme.typography.titleLarge)
        Note("Ctrl+Cなどのショートカットは、刻印どおりの場所のままです。")
        Choice(layouts, typing.hardLetters) { change(typing.copy(hardLetters = it)) }
        Text("自分の並び", style = MaterialTheme.typography.titleLarge)
        Note("JSONのファイルを1つ読み込めます。画面のQWERTYで選んでいる並びを書き出すと、ひな形になります。")
        Buttons(letterActions, "消す")
        Text("ローマ字", style = MaterialTheme.typography.titleLarge)
        Note("「打つ文字、かな、残り」をタブで区切った表か、JSONを読み込めます。Google 日本語入力のローマ字テーブルも同じ形です。書いた規則だけが変わり、ほかは元のまま使えます。")
        if (rules.isEmpty()) Text("元のローマ字表を使っています。") else {
            Text("${rules.size}件の規則を重ねています。")
            Text(
                rules.take(SHOWN).joinToString("\n") { "${it.keys}　${(it.kana + it.rest).ifEmpty { "(使わない)" }}" } + if (rules.size > SHOWN) "\n…" else "",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Buttons(romajiActions, "元に戻す")
    }
}

/** 一覧に出す規則の数 */
private const val SHOWN = 8

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Choice(layouts: List<LetterLayout>, chosen: LetterLayout, choose: (LetterLayout) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (layout in layouts) FilterChip(layout.name == chosen.name, { choose(layout) }, { Text(layout.name) })
    }
    Text(chosen.rows.joinToString("\n") { it.toList().joinToString(" ") }, fontFamily = FontFamily.Monospace)
}

@Composable
private fun Buttons(actions: TableActions, remove: String) = Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    OutlinedButton(actions.import) { Text("読み込む") }
    actions.export?.let { OutlinedButton(it) { Text("書き出す") } }
    actions.remove?.let { OutlinedButton(it) { Text(remove) } }
}

@Composable
private fun Note(text: String) = Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
