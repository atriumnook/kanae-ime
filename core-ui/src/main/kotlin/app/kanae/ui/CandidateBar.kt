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
import androidx.compose.foundation.layout.offset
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 上に文節、下に候補の2段。打っていなくても高さは変えない。打つたびにキーの位置が動くのを防ぐ。
 * [tools] は、打っていない間に、2段分の高さの中央に出すもの。
 */
@Composable
internal fun CandidateBar(
    state: KeyboardUiState,
    onAction: (KeyAction) -> Unit,
    isExpanded: Boolean,
    onExpand: (Boolean) -> Unit,
    /** 長押しした候補 */
    held: Int?,
    onHold: (Int?) -> Unit,
    /** 打っている途中でも、候補の代わりに [tools] を出す */
    showsTools: Boolean,
    tools: @Composable () -> Unit,
) {
    // 高さが決まっているので、端末の文字を大きくしていても、入る大きさにとどめる
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, minOf(density.fontScale, 1f))) {
        if (state.isComposing) Column {
            SegmentBar(state) { onExpand(false); onAction(it) }
            Row(Modifier.fillMaxWidth().height(BAR_ROW), verticalAlignment = Alignment.CenterVertically) {
                if (showsTools) {
                    tools()
                } else if (held != null && held in state.candidates.indices) {
                    CandidateMenu(held, state.candidates[held], onAction) { onHold(null) }
                } else if (state.candidates.isNotEmpty()) {
                    CandidateRow(state, onAction, isExpanded, onExpand, onHold, BAR_ROW)
                }
            }
        } else Box(Modifier.fillMaxWidth().height(BAR_ROW * 2), contentAlignment = Alignment.Center) {
            if (state.candidates.isEmpty() || showsTools) tools() else Row(Modifier.height(44.dp)) {
                CandidateRow(state, onAction, isExpanded, onExpand, onHold, 44.dp)
            }
            if (state.status == ConversionStatus.BUILTIN) StatusLabel(state.status, Modifier.align(Alignment.TopEnd).padding(horizontal = 12.dp))
        }
    }
}

@Composable
private fun RowScope.CandidateRow(
    state: KeyboardUiState, onAction: (KeyAction) -> Unit, isExpanded: Boolean, onExpand: (Boolean) -> Unit, onHold: (Int) -> Unit, height: Dp,
) {
    Candidates(state, onAction, onHold, height, Modifier.weight(1f))
    if (isExpanded) {
        BarButton(KeyIcon.UP, "候補の一覧を閉じる", height = height) { onExpand(false) }
    } else {
        BarButton(KeyIcon.DOWN, "候補をすべて見る", height = height) { onExpand(true) }
    }
}

/** 長押しした候補に、できること */
@Composable
private fun RowScope.CandidateMenu(index: Int, candidate: CandidateItem, onAction: (KeyAction) -> Unit, close: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val feedback = LocalKeyFeedback.current
    Text(
        candidate.text, Modifier.weight(1f).padding(start = 12.dp, end = 4.dp),
        color = colors.onSurfaceVariant, fontSize = 14.sp, lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
    @Composable
    fun choice(label: String, action: KeyAction) = Box(
        Modifier
            .fillMaxHeight()
            .padding(horizontal = 2.dp, vertical = 1.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(colors.secondaryContainer)
            .clickable(role = Role.Button) { feedback.press(KeySound.STANDARD); close(); onAction(action) }
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = colors.onSecondaryContainer, fontSize = 14.sp, fontWeight = FontWeight.Medium, lineHeight = 18.sp, maxLines = 1) }
    if (candidate.canPin) choice(if (candidate.isPinned) "固定を解除" else "先頭に固定", KeyAction.PinCandidate(index))
    if (candidate.canForget) choice("学習から消す", KeyAction.ForgetCandidate(index))
    BarButton(KeyIcon.CLOSE, "候補に戻る", height = BAR_ROW, onClick = close)
}

/** 絵だけのボタン。キーと紛れないよう、地の色はつけない */
@Composable
internal fun BarButton(icon: KeyIcon, description: String, isOn: Boolean = false, height: Dp = 44.dp, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    BarButton(description, onClick, height) { KeyIconImage(icon, if (isOn) colors.primary else it) }
}

@Composable
internal fun BarButton(description: String, onClick: () -> Unit, height: Dp = 44.dp, content: @Composable (Color) -> Unit) {
    val feedback = LocalKeyFeedback.current
    Box(
        Modifier
            .size(width = 48.dp, height = height)
            .clip(RoundedCornerShape(10.dp))
            .clickable(role = Role.Button) { feedback.press(KeySound.STANDARD); onClick() }
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { content(MaterialTheme.colorScheme.onSurfaceVariant) }
}

@Composable
private fun Candidates(state: KeyboardUiState, onAction: (KeyAction) -> Unit, onHold: (Int) -> Unit, height: Dp, modifier: Modifier) {
    val listState = rememberLazyListState()
    // 押して選んだ候補は見えているので、並びを動かさない
    var tapped by remember { mutableStateOf<Pair<List<CandidateItem>, Int>?>(null) }
    LaunchedEffect(state.candidates, state.selected, state.numberedFrom) {
        if (tapped == state.candidates to state.selected) return@LaunchedEffect
        tapped = null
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
            CandidateChip(candidate, index == state.selected, height, state.numberOf(index), { onHold(index) }) {
                tapped = state.candidates to index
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
            CandidateChip(candidate, index == state.selected, 44.dp, state.numberOf(index), { onHold(index) }) { onChoose(index) }
        }
    }
}

const val NUMBERED_CANDIDATES = 9

private fun KeyboardUiState.numberOf(index: Int): Int? = numberedFrom?.let { index - it + 1 }?.takeIf { it in 1..NUMBERED_CANDIDATES }

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CandidateChip(
    candidate: CandidateItem, isSelected: Boolean, height: Dp, number: Int?, onHold: () -> Unit, onClick: () -> Unit,
) {
    val feedback = LocalKeyFeedback.current
    val colors = MaterialTheme.colorScheme
    val (background, color) = if (isSelected) colors.chosen() else colors.surfaceVariant to colors.onSurfaceVariant
    val size = LocalTyping.current.candidateSize
    val isLow = height == BAR_ROW
    Box(
        Modifier
            .height(height)
            .padding(horizontal = 2.dp, vertical = if (isLow) 1.dp else 4.dp)
            .clip(RoundedCornerShape(if (isLow) 8.dp else 10.dp))
            .background(background)
            .combinedClickable(
                onLongClickLabel = "固定や、学習の消去",
                onLongClick = if (candidate.canPin || candidate.canForget) ({ feedback.step(); onHold() }) else null,
            ) { feedback.press(KeySound.STANDARD); onClick() }
            .semantics { selected = isSelected }
            .defaultMinSize(minWidth = size.minWidthDp.dp)
            .padding(horizontal = size.paddingDp.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (candidate.isCorrection) {
                Text("もしかして", Modifier.height(10.dp), color = color.copy(alpha = 0.75f), fontSize = 9.sp, fontWeight = FontWeight.Medium, lineHeight = 10.sp)
            }
            // 30dpの段に2行を入れるときは、下が欠けないように上げる
            Row(Modifier.offset(y = if (isLow && candidate.isCorrection) (-2).dp else 0.dp), verticalAlignment = Alignment.CenterVertically) {
                number?.let { Text("$it", Modifier.padding(end = 6.dp), color = color.copy(alpha = 0.75f), fontSize = 11.sp, lineHeight = 14.sp) }
                Text(
                    candidate.text,
                    color = color,
                    fontSize = (if (candidate.isCorrection) minOf(14, size.sp) else size.sp).sp,
                    lineHeight = if (candidate.isCorrection) 18.sp else 24.sp,
                    maxLines = 1,
                )
            }
        }
    }
}
