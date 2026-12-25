package app.kanae.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** 候補バーとキーボード本体。IME のウィンドウにはこれだけを載せる。 */
@Composable
fun KeyboardView(
    state: KeyboardUiState,
    onAction: (KeyAction) -> Unit,
    modifier: Modifier = Modifier,
    keyHeight: Dp = 52.dp,
) {
    Column(
        modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 2.dp, vertical = 2.dp),
    ) {
        CandidateBar(state, onAction)
        when (state.layout) {
            KeyboardLayout.FLICK_KANA, KeyboardLayout.FLICK_LATIN -> FlickKeyboard(state, onAction, keyHeight)
            KeyboardLayout.FULL_QWERTY, KeyboardLayout.SPLIT_QWERTY -> QwertyKeyboard(state, onAction, keyHeight)
        }
    }
}
