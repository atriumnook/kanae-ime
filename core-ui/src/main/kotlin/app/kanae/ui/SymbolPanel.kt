package app.kanae.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 一覧の、いま見ている場所。[kind] が null なら最近使ったもの */
internal class SymbolPlace(first: Int?) {
    var kind by mutableStateOf(first)
    var group by mutableStateOf(0)
}

/** 開いたときは、使ったことがあれば「最近」を出す */
@Composable
internal fun rememberSymbolPlace(state: KeyboardUiState): SymbolPlace =
    remember(state.pane) { SymbolPlace(if (state.recentSymbols.isEmpty()) 0 else null) }

/** 候補バーの場所に出す、分類の見出し */
@Composable
internal fun SymbolGroups(book: SymbolBook, place: SymbolPlace) {
    val groups = place.kind?.let(book.kinds::getOrNull)?.groups?.map { it.name } ?: listOf("最近使ったもの")
    LazyRow(verticalAlignment = Alignment.CenterVertically) {
        itemsIndexed(groups) { index, name -> Chip(name, index == place.group) { place.group = index } }
    }
}

@Composable
internal fun SymbolPanel(state: KeyboardUiState, book: SymbolBook, place: SymbolPlace, onAction: (KeyAction) -> Unit, height: Dp) {
    // 選ぶたびに並びが変わると続けて打てないので、開いたときの順のまま見せる
    val recent = remember { state.recentSymbols }
    val kind = place.kind?.let(book.kinds::getOrNull)
    val items = if (kind == null) recent else kind.groups[place.group.coerceIn(kind.groups.indices)].items
    val onPick: (String) -> Unit = { onAction(KeyAction.Symbol(it)) }
    Column(Modifier.fillMaxWidth().height(height)) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            key(place.kind, place.group) {
                if (items.any { it.isWord() }) Words(items, onPick) else Grid(items, onPick)
            }
        }
        PanelKeys(state, onAction) {
            BarButton(KeyIcon.RECENT, "最近使ったもの", isOn = place.kind == null) { place.kind = null; place.group = 0 }
            book.kinds.forEachIndexed { index, k -> Chip(k.name, index == place.kind) { place.kind = index; place.group = 0 } }
        }
    }
}

/** 一覧の下の段。左端で文字に戻り、右端で消す */
@Composable
internal fun PanelKeys(state: KeyboardUiState, onAction: (KeyAction) -> Unit, middle: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
        TapKey("文字に戻る", KeyStyle.FUNCTION, { onAction(KeyAction.ShowPane(Pane.LETTERS)) }, Modifier.weight(1f), waits = true) {
            Text(if (state.isJapanese) "あ" else "ABC", color = it, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        }
        Row(Modifier.weight(4f), verticalAlignment = Alignment.CenterVertically) { middle() }
        BackspaceKey(onAction, Modifier.weight(1f))
    }
}

/** 1文字のものを、同じ幅のます目に並べる */
@Composable
private fun Grid(items: List<String>, onPick: (String) -> Unit) {
    LazyVerticalGrid(GridCells.Adaptive(42.dp)) {
        items(items) { Item(it, 24, Modifier.fillMaxWidth(), onPick) }
    }
}

/** 顔文字のように長さがまちまちなものを、詰めて並べる */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Words(items: List<String>, onPick: (String) -> Unit) {
    FlowRow(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        items.forEach { Item(it, if (it.isWord()) 15 else 22, Modifier.padding(horizontal = 6.dp), onPick) }
    }
}

@Composable
private fun Item(text: String, size: Int, modifier: Modifier, onPick: (String) -> Unit) {
    val feedback = LocalKeyFeedback.current
    Box(
        Modifier
            .height(42.dp)
            .clip(RoundedCornerShape(LocalTyping.current.radiusDp.dp))
            .clickable { feedback.press(KeySound.STANDARD); onPick(text) }
            .defaultMinSize(minWidth = 42.dp)
            .then(modifier),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = MaterialTheme.colorScheme.onSurface, fontSize = size.sp, maxLines = 1) }
}

@Composable
private fun Chip(name: String, isSelected: Boolean, onClick: () -> Unit) {
    val feedback = LocalKeyFeedback.current
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier
            .height(36.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (isSelected) colors.primaryContainer else colors.surfaceVariant)
            .clickable { feedback.press(KeySound.STANDARD); onClick() }
            .semantics { selected = isSelected }
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            name,
            color = if (isSelected) colors.onPrimaryContainer else colors.onSurfaceVariant,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

/** 顔文字のように、ます目に入らないもの。家族や旗の絵文字は、見た目は1文字でも長さは2を超える */
private fun String.isWord() = length > 2 && codePointAt(0) < 0x1F000 && '\uFE0F' !in this
