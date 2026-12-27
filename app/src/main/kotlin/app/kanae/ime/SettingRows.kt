package app.kanae.ime

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kanae.ui.KeyIcon
import app.kanae.ui.KeyIconImage
import kotlin.math.roundToInt

// 設定の各画面で使う行。大きさと余白は、見本で決めたもの

private val small @Composable get() = MaterialTheme.typography.bodyMedium
private val row = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 24.dp, vertical = 12.dp)

/** 戻るボタンと、画面の名前 */
@Composable
internal fun PageTitle(title: String, back: () -> Unit) = Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
    IconButton(back, Modifier.semantics { contentDescription = "戻る" }) { KeyIconImage(KeyIcon.LEFT, LocalContentColor.current) }
    Text(title, Modifier.semantics { heading() }, fontSize = 22.sp, lineHeight = 28.sp)
}

@Composable
internal fun SectionTitle(title: String) = Text(
    title, Modifier.padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 4.dp).semantics { heading() },
    color = MaterialTheme.colorScheme.primary, style = small, fontWeight = FontWeight.Medium,
)

@Composable
internal fun Note(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier.padding(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = small)

@Composable
private fun Labels(title: String, note: String?, modifier: Modifier = Modifier) = Column(modifier) {
    Text(title)
    note?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = small) }
}

/** [onClick] があれば、押すと別の画面や確認に移る。[actions] は右端に置くボタン */
@Composable
internal fun PlainRow(title: String, note: String? = null, onClick: (() -> Unit)? = null, actions: @Composable () -> Unit = {}) = Row(
    (if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick)).then(row),
    Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
) {
    Labels(title, note, Modifier.weight(1f))
    actions()
}

@Composable
internal fun SwitchRow(title: String, checked: Boolean, note: String? = null, change: (Boolean) -> Unit) = Row(
    Modifier.toggleable(checked, role = Role.Switch, onValueChange = change).then(row),
    Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
) {
    Labels(title, note, Modifier.weight(1f))
    Switch(checked, null)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> Chips(choices: List<Pair<T, String>>, chosen: T, choose: (T) -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    for ((value, label) in choices) FilterChip(
        value == chosen, { choose(value) }, { Text(label, style = small, fontWeight = FontWeight.Medium) },
        Modifier.heightIn(min = 44.dp), shape = RoundedCornerShape(8.dp),
    )
}

@Composable
internal fun <T> ChoiceRow(title: String, choices: List<Pair<T, String>>, chosen: T, choose: (T) -> Unit) = Column(row, Arrangement.spacedBy(8.dp)) {
    Text(title)
    Chips(choices, chosen, choose)
}

/** 名前と選択肢を1行に並べる。選択肢が2つか3つで、短いとき */
@Composable
internal fun <T> LineChoiceRow(title: String, choices: List<Pair<T, String>>, chosen: T, choose: (T) -> Unit) =
    Row(row, Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f))
        Chips(choices, chosen, choose)
    }

/** 両端の「−」と「＋」で1段ずつ、つまみで大きく動かす */
@Composable
internal fun StepRow(title: String, value: Int, range: IntRange, step: Int = 1, show: (Int) -> String = Int::toString, change: (Int) -> Unit) = Column(Modifier.padding(vertical = 12.dp)) {
    fun set(next: Int) = next.coerceIn(range).let { if (it != value) change(it) }
    Row(Modifier.padding(horizontal = 24.dp)) {
        Text(title, Modifier.weight(1f))
        Text(show(value), color = MaterialTheme.colorScheme.onSurfaceVariant, style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"))
    }
    // ボタンの余白の分だけ外へ出し、絵の端を文字の端にそろえる
    Row(Modifier.padding(horizontal = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        StepButton(KeyIcon.MINUS, "${title}を下げる", value > range.first) { set(value - step) }
        Slider(
            value.toFloat(), { set(range.first + ((it - range.first) / step).roundToInt() * step) },
            Modifier.weight(1f).semantics { contentDescription = title; stateDescription = show(value) },
            valueRange = range.first.toFloat()..range.last.toFloat(), steps = (range.last - range.first) / step - 1,
            colors = SliderDefaults.colors(activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent),
        )
        StepButton(KeyIcon.PLUS, "${title}を上げる", value < range.last) { set(value + step) }
    }
}

@Composable
private fun StepButton(icon: KeyIcon, name: String, enabled: Boolean, onClick: () -> Unit) =
    IconButton(onClick, Modifier.semantics { contentDescription = name }, enabled) { KeyIconImage(icon, LocalContentColor.current) }

/** 横に並べたボタン */
@Composable
internal fun ButtonRow(vararg buttons: Pair<String, () -> Unit>) = Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
    for ((label, onClick) in buttons) OutlinedButton(onClick, Modifier.weight(1f).heightIn(min = 44.dp)) { Text(label, maxLines = 1) }
}

/** ファイルの読み書きなどの結果。送った先が見えなくても読めるよう、画面の下に置く */
@Composable
internal fun ColumnScope.Result(message: String?) {
    message?.let { Text(it, Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp), color = MaterialTheme.colorScheme.primary, style = small) }
}
