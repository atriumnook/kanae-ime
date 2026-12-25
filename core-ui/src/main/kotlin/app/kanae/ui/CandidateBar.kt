package app.kanae.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 候補がなくても高さは変えない。打つたびにキーの位置が動くのを防ぐ。 */
@Composable
internal fun CandidateBar(state: KeyboardUiState, onAction: (KeyAction) -> Unit) {
    Column {
        StatusRow(state)
        Candidates(state, onAction)
    }
}

/** 左に変換前の読み、右に変換の様子。 */
@Composable
private fun StatusRow(state: KeyboardUiState) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth().height(16.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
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
private fun Candidates(state: KeyboardUiState, onAction: (KeyAction) -> Unit) {
    val listState = rememberLazyListState()
    LaunchedEffect(state.candidates, state.selected) {
        if (state.candidates.isNotEmpty()) listState.scrollToItem(state.selected ?: 0)
    }
    LazyRow(Modifier.fillMaxWidth().height(44.dp), listState) {
        itemsIndexed(state.candidates) { index, candidate ->
            val isSelected = index == state.selected
            val colors = MaterialTheme.colorScheme
            Box(
                Modifier
                    .fillMaxHeight()
                    .padding(horizontal = 2.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (isSelected) colors.primaryContainer else colors.surfaceVariant)
                    .clickable { onAction(KeyAction.ChooseCandidate(index)) }
                    .semantics { selected = isSelected }
                    .defaultMinSize(minWidth = 44.dp)
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                val color = if (isSelected) colors.onPrimaryContainer else colors.onSurfaceVariant
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (candidate.isCorrection) {
                        Text("もしかして", color = color.copy(alpha = 0.75f), fontSize = 9.sp, fontWeight = FontWeight.Medium, lineHeight = 10.sp)
                    }
                    Text(
                        candidate.text,
                        color = color,
                        fontSize = if (candidate.isCorrection) 15.sp else 17.sp,
                        lineHeight = if (candidate.isCorrection) 18.sp else 24.sp,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
