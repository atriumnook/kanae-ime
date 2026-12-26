package app.kanae.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 候補がなくても高さは変えない。打つたびにキーの位置が動くのを防ぐ。[tools] は、候補がない間に出すもの。 */
@Composable
internal fun CandidateBar(
    state: KeyboardUiState,
    onAction: (KeyAction) -> Unit,
    isExpanded: Boolean,
    onExpand: (Boolean) -> Unit,
    /** 長押しした候補 */
    held: Int?,
    onHold: (Int?) -> Unit,
    tools: @Composable () -> Unit,
) {
    Column {
        StatusRow(state)
        Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
            when {
                held != null && held in state.candidates.indices -> CandidateMenu(held, state.candidates[held], onAction) { onHold(null) }
                state.candidates.isNotEmpty() -> {
                    Candidates(state, onAction, onHold, Modifier.weight(1f))
                    if (isExpanded) {
                        BarButton(KeyIcon.UP, "候補の一覧を閉じる") { onExpand(false) }
                    } else {
                        BarButton(KeyIcon.DOWN, "候補をすべて見る") { onExpand(true) }
                    }
                }
                !state.isComposing -> tools()
            }
        }
    }
}

/** 長押しした候補に、できること */
@Composable
private fun RowScope.CandidateMenu(index: Int, candidate: CandidateItem, onAction: (KeyAction) -> Unit, close: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val feedback = LocalKeyFeedback.current
    Text(
        candidate.text, Modifier.weight(1f).padding(start = 12.dp, end = 4.dp),
        color = colors.onSurfaceVariant, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
    @Composable
    fun choice(label: String, action: KeyAction) = Box(
        Modifier
            .fillMaxHeight()
            .padding(horizontal = 2.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(colors.secondaryContainer)
            .clickable(role = Role.Button) { feedback.press(KeySound.STANDARD); close(); onAction(action) }
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = colors.onSecondaryContainer, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1) }
    if (candidate.canPin) choice(if (candidate.isPinned) "固定を解除" else "先頭に固定", KeyAction.PinCandidate(index))
    if (candidate.canForget) choice("学習から消す", KeyAction.ForgetCandidate(index))
    BarButton(KeyIcon.CLOSE, "候補に戻る", onClick = close)
}

/** 絵だけのボタン。キーと紛れないよう、地の色はつけない */
@Composable
internal fun BarButton(icon: KeyIcon, description: String, isOn: Boolean = false, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    BarButton(description, onClick) { KeyIconImage(icon, if (isOn) colors.primary else it) }
}

@Composable
internal fun BarButton(description: String, onClick: () -> Unit, content: @Composable (Color) -> Unit) {
    val feedback = LocalKeyFeedback.current
    Box(
        Modifier
            .size(width = 48.dp, height = 44.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(role = Role.Button) { feedback.press(KeySound.STANDARD); onClick() }
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { content(MaterialTheme.colorScheme.onSurfaceVariant) }
}

/** 左に変換前の読み、右に変換の様子。 */
@Composable
private fun StatusRow(state: KeyboardUiState) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    // 読み上げでは、選ぶ候補が替わるたびに声に出す
    val chosen = state.selected?.let { index -> state.candidates.getOrNull(index)?.let { "${it.text}、${index + 1}番目" } }
    val announced = if (chosen == null) Modifier else Modifier.semantics { liveRegion = LiveRegionMode.Polite; contentDescription = chosen }
    Row(announced.fillMaxWidth().height(16.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        // 長い読みは、いま打っている末尾を見せる
        Box(Modifier.weight(1f).clipToBounds(), contentAlignment = Alignment.CenterStart) {
            Text(state.reading.takeLast(READING_CHARS), color = color, fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1)
        }
        state.status?.let {
            Text(it.label, color = color.copy(alpha = 0.75f), fontSize = 10.sp, fontWeight = FontWeight.Medium, lineHeight = 14.sp, maxLines = 1)
        }
    }
}

private const val READING_CHARS = 24

@Composable
private fun Candidates(state: KeyboardUiState, onAction: (KeyAction) -> Unit, onHold: (Int) -> Unit, modifier: Modifier) {
    val listState = rememberLazyListState()
    LaunchedEffect(state.candidates, state.selected, state.numberedFrom) {
        // 番号の付いた9つが、できるだけ入るように出す
        state.numberedFrom?.let { from ->
            listState.scrollToItem(from)
            val shown = listState.layoutInfo.visibleItemsInfo.find { it.index == state.selected }
            if (shown != null && shown.offset + shown.size <= listState.layoutInfo.viewportEndOffset) return@LaunchedEffect
        }
        val target = state.selected ?: 0
        val isThere = listState.firstVisibleItemIndex == target && listState.firstVisibleItemScrollOffset == 0
        if (state.candidates.isNotEmpty() && !isThere) listState.scrollToItem(target)
    }
    LazyRow(modifier.fillMaxHeight(), listState) {
        itemsIndexed(state.candidates) { index, candidate ->
            CandidateChip(candidate, index == state.selected, Modifier.fillMaxHeight(), state.numberOf(index), { onHold(index) }) {
                onAction(KeyAction.ChooseCandidate(index))
            }
        }
    }
}

/** キーの代わりに、候補をすべて並べる */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CandidatePanel(state: KeyboardUiState, onChoose: (Int) -> Unit, onHold: (Int) -> Unit, height: Dp) {
    FlowRow(Modifier.fillMaxWidth().height(height).verticalScroll(rememberScrollState())) {
        state.candidates.forEachIndexed { index, candidate ->
            CandidateChip(candidate, index == state.selected, Modifier.height(44.dp), state.numberOf(index), { onHold(index) }) { onChoose(index) }
        }
    }
}

const val NUMBERED_CANDIDATES = 9

private fun KeyboardUiState.numberOf(index: Int): Int? = numberedFrom?.let { index - it + 1 }?.takeIf { it in 1..NUMBERED_CANDIDATES }

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CandidateChip(
    candidate: CandidateItem, isSelected: Boolean, modifier: Modifier, number: Int?, onHold: () -> Unit, onClick: () -> Unit,
) {
    val feedback = LocalKeyFeedback.current
    val colors = MaterialTheme.colorScheme
    val size = LocalTyping.current.candidateSize
    Box(
        modifier
            .padding(horizontal = 2.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (isSelected) colors.primaryContainer else colors.surfaceVariant)
            .combinedClickable(
                onLongClickLabel = "固定や、学習の消去",
                onLongClick = if (candidate.canPin || candidate.canForget) ({ feedback.step(); onHold() }) else null,
            ) { feedback.press(KeySound.STANDARD); onClick() }
            .semantics { selected = isSelected }
            .defaultMinSize(minWidth = size.minWidthDp.dp)
            .padding(horizontal = size.paddingDp.dp),
        contentAlignment = Alignment.Center,
    ) {
        val color = if (isSelected) colors.onPrimaryContainer else colors.onSurfaceVariant
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (candidate.isCorrection) {
                Text("もしかして", color = color.copy(alpha = 0.75f), fontSize = 9.sp, fontWeight = FontWeight.Medium, lineHeight = 10.sp)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                number?.let { Text("$it", Modifier.padding(end = 6.dp), color = color.copy(alpha = 0.75f), fontSize = 11.sp, lineHeight = 14.sp) }
                Text(
                    candidate.text,
                    color = color,
                    fontSize = (if (candidate.isCorrection) minOf(15, size.sp) else size.sp).sp,
                    lineHeight = if (candidate.isCorrection) 18.sp else 24.sp,
                    maxLines = 1,
                )
            }
        }
    }
}
