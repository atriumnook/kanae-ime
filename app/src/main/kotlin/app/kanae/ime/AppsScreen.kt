package app.kanae.ime

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.kanae.bridge.Language

/** [id] はパッケージ名 */
data class AppName(val id: String, val label: String)

private val CHOICES = listOf(null to "おまかせ", Language.JAPANESE to "日本語", Language.ENGLISH to "英字")

/** アプリごとに、入力を始める言語を決める。[apps] が null の間は、名前を調べている */
@Composable
fun AppsScreen(
    apps: List<AppName>?,
    languages: Map<String, Language>,
    change: (Map<String, Language>) -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by remember { mutableStateOf("") }
    // 開いたときに決めてあったものを上に集める。選んだとたんに行が動くと、押し間違える
    val sorted = remember(apps) { apps?.sortedBy { it.id !in languages } }
    val shown = sorted?.filter { it.label.contains(query, ignoreCase = true) }
    Column(modifier.padding(horizontal = 24.dp), Arrangement.spacedBy(12.dp)) {
        Text("アプリごとの始める言語", Modifier.padding(top = 24.dp), style = MaterialTheme.typography.headlineMedium)
        Text("おまかせは日本語から始め、URLやメールアドレスの欄だけ英字にします。", color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("探す") }, singleLine = true)
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            when {
                shown == null -> item { Text("アプリの一覧を読んでいます。") }
                shown.isEmpty() -> item { Text("見つかりません。") }
                else -> items(shown, { it.id }) { app ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        Text(app.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for ((language, name) in CHOICES) FilterChip(
                                languages[app.id] == language,
                                { change(if (language == null) languages - app.id else languages + (app.id to language)) },
                                { Text(name) },
                            )
                        }
                    }
                }
            }
        }
    }
}
