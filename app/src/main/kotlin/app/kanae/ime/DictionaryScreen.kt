package app.kanae.ime

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.kanae.bridge.Phrase
import app.kanae.bridge.UserWord

/** 編集の対象。[old] が null なら新しく足す */
sealed interface Entry {
    data class Word(val value: UserWord, val old: UserWord? = null) : Entry
    data class Fixed(val value: Phrase, val old: Phrase? = null) : Entry
}

private enum class EntryKind(val label: String) { WORDS("単語"), PHRASES("定型文"), PINS("固定") }

/** 画面で選べる品詞。読み込んだ単語がほかの品詞を持っていれば、それはそのまま保つ */
private val PARTS = listOf(
    "名詞", "名詞サ変", "名詞形動", "固有名詞", "人名", "姓", "名", "組織", "地名", "形容詞", "短縮よみ", "顔文字", "抑制単語",
)

private val PART_NOTES = mapOf(
    "名詞サ変" to "例: 検索(する)",
    "名詞形動" to "例: 静か(な)",
    "形容詞" to "「い」で終わる形で入力",
    "短縮よみ" to "よみが完全に一致したときだけ表示",
    "抑制単語" to "候補に表示しない",
)

/** 登録した単語、定型文、固定した候補の一覧。足す、直す、消す、書き出す、読み込む。 */
@Composable
fun DictionaryScreen(
    data: UserData,
    change: (UserData) -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit,
    /** 書き出しや読み込みの結果 */
    message: String?,
    back: () -> Unit,
    modifier: Modifier = Modifier,
    initial: Entry? = null,
    /** 読みの欄に付ける、キーボードへの頼みごと */
    readingOptions: KeyboardOptions = KeyboardOptions.Default,
) {
    var kind by remember { mutableStateOf(if (initial is Entry.Fixed) EntryKind.PHRASES else EntryKind.WORDS) }
    var query by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf(initial) }
    val words = remember(data.words, query) { data.words.filter { query in it.reading || query in it.surface } }
    val phrases = remember(data.phrases, query) { data.phrases.filter { query in it.reading || query in it.text } }
    val pins = remember(data.pins, query) { data.pins.filter { query in it.reading || query in it.text } }

    Column(modifier) {
        PageTitle("ユーザー辞書", back)
        Column(Modifier.padding(horizontal = 24.dp)) {
            Chips(EntryKind.entries.map { it to it.label }, kind) { kind = it }
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("検索") }, singleLine = true)
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            when (kind) {
                EntryKind.WORDS -> {
                    if (words.isEmpty()) item { Empty(query, "登録した単語はありません") }
                    items(words) { Item(it.surface, "${it.reading}　${it.pos}", onClick = { editing = Entry.Word(it, it) }) }
                }
                EntryKind.PHRASES -> {
                    if (phrases.isEmpty()) item { Empty(query, "登録した定型文はありません") }
                    items(phrases) { Item(it.text, it.reading.ifEmpty { "よみなし" }, onClick = { editing = Entry.Fixed(it, it) }) }
                }
                EntryKind.PINS -> {
                    if (pins.isEmpty()) item { Empty(query, "固定した候補はありません。変換候補を長押しすると固定できます。") }
                    items(pins) { pin ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Item(pin.text, pin.reading, Modifier.weight(1f))
                            TextButton({ change(data.copy(pins = data.pins - pin)) }) { Text("固定を解除") }
                        }
                    }
                }
            }
        }
        Result(message)
        ButtonRow("エクスポート" to onExport, "インポート" to onImport)
        if (kind != EntryKind.PINS) Button(
            { editing = if (kind == EntryKind.PHRASES) Entry.Fixed(Phrase("")) else Entry.Word(UserWord("", "")) },
            Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 16.dp).heightIn(min = 44.dp),
        ) { Text(if (kind == EntryKind.PHRASES) "定型文を追加" else "単語を追加") }
    }

    fun close(next: UserData? = null) { next?.let(change); editing = null }
    when (val entry = editing) {
        null -> Unit
        is Entry.Word -> WordDialog(
            entry.value, isNew = entry.old == null, readingOptions,
            save = { close(data.copy(words = data.words.replaced(entry.old, it))) },
            delete = { close(data.copy(words = data.words - it)) }, cancel = { close() },
        )
        is Entry.Fixed -> PhraseDialog(
            entry.value, isNew = entry.old == null, readingOptions,
            save = { close(data.copy(phrases = data.phrases.replaced(entry.old, it))) },
            delete = { close(data.copy(phrases = data.phrases - it)) }, cancel = { close() },
        )
    }
}

/** 直すときは同じ場所に、足すときは先頭に置く */
private fun <T> List<T>.replaced(old: T?, new: T): List<T> =
    if (old == null) listOf(new) + (this - new) else map { if (it == old) new else it }.distinct()

@Composable
private fun Empty(query: String, note: String) = Text(
    if (query.isEmpty()) note else "該当なし",
    Modifier.padding(horizontal = 24.dp, vertical = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
)

@Composable
private fun Item(title: String, note: String, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    Column(modifier.fillMaxWidth().then(if (onClick == null) Modifier else Modifier.clickable(onClick = onClick)).heightIn(min = 56.dp).padding(horizontal = 24.dp, vertical = 8.dp), Arrangement.Center) {
        Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(note, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun WordDialog(
    word: UserWord, isNew: Boolean, readingOptions: KeyboardOptions, save: (UserWord) -> Unit, delete: (UserWord) -> Unit, cancel: () -> Unit,
) {
    var reading by remember { mutableStateOf(word.reading) }
    var surface by remember { mutableStateOf(word.surface) }
    var part by remember { mutableStateOf(word.pos) }
    var choosing by remember { mutableStateOf(false) }
    EntryDialog(
        if (isNew) "単語を追加" else "単語を編集",
        canSave = reading.isNotBlank() && surface.isNotBlank() && !reading.hasKanji(),
        save = { save(UserWord(reading.trim().withoutTabs(), surface.trim().withoutTabs(), part)) },
        delete = if (isNew) null else ({ delete(word) }), cancel = cancel,
    ) {
        OutlinedTextField(surface, { surface = it }, Modifier.fillMaxWidth(), label = { Text("単語") }, singleLine = true)
        ReadingField(reading, { reading = it }, "よみ", readingOptions)
        Box {
            OutlinedButton({ choosing = true }, Modifier.fillMaxWidth()) { Text("品詞: $part") }
            DropdownMenu(choosing, { choosing = false }) {
                for (p in PARTS) DropdownMenuItem({ Text(p) }, { part = p; choosing = false })
            }
        }
        PART_NOTES[part]?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun PhraseDialog(
    phrase: Phrase, isNew: Boolean, readingOptions: KeyboardOptions, save: (Phrase) -> Unit, delete: (Phrase) -> Unit, cancel: () -> Unit,
) {
    var text by remember { mutableStateOf(phrase.text) }
    var reading by remember { mutableStateOf(phrase.reading) }
    EntryDialog(
        if (isNew) "定型文を追加" else "定型文を編集",
        canSave = text.isNotBlank() && !reading.hasKanji(),
        save = { save(Phrase(text, reading.trim().withoutTabs())) },
        delete = if (isNew) null else ({ delete(phrase) }), cancel = cancel,
    ) {
        OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), label = { Text("定型文") }, minLines = 3, maxLines = 6)
        ReadingField(reading, { reading = it }, "よみ(任意)", readingOptions)
    }
}

/** 漢字が混ざった読みは打っても引けないので、保存する前に知らせる */
@Composable
private fun ReadingField(value: String, change: (String) -> Unit, label: String, options: KeyboardOptions) = OutlinedTextField(
    value, change, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true, keyboardOptions = options,
    isError = value.hasKanji(),
    supportingText = if (value.hasKanji()) ({ Text("よみはひらがなで入力してください") }) else null,
)

private fun String.hasKanji() = codePoints().anyMatch(Character::isIdeographic)

/** 1行に1語の形を崩す文字を除く */
private fun String.withoutTabs() = replace(Regex("[\\t\\r\\n]+"), " ")

@Composable
private fun EntryDialog(
    title: String, canSave: Boolean, save: () -> Unit, delete: (() -> Unit)?, cancel: () -> Unit, content: @Composable () -> Unit,
) = AlertDialog(
    onDismissRequest = cancel,
    title = { Text(title) },
    text = { Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { content() } },
    confirmButton = { TextButton(save, enabled = canSave) { Text("保存") } },
    dismissButton = {
        Row {
            delete?.let { TextButton(it) { Text("削除") } }
            TextButton(cancel) { Text("キャンセル") }
        }
    },
)
