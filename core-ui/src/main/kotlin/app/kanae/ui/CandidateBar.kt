package app.kanae.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 候補がなくても高さは変えない。打つたびにキーの位置が動くのを防ぐ。 */
@Composable
internal fun CandidateBar(state: KeyboardUiState, onAction: (KeyAction) -> Unit) {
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
                Text(
                    candidate,
                    color = if (isSelected) colors.onPrimaryContainer else colors.onSurfaceVariant,
                    fontSize = 17.sp,
                    maxLines = 1,
                )
            }
        }
    }
}
