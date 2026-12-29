package app.kanae.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** 候補バーとキーボード本体。IME のウィンドウにはこれだけを載せる。[keyHeight] は、設定で変える前の標準の高さ。 */
@Composable
fun KeyboardView(
    state: KeyboardUiState,
    onAction: (KeyAction) -> Unit,
    modifier: Modifier = Modifier,
    keyHeight: Dp = 52.dp,
    settings: TypingSettings = TypingSettings(),
    symbols: SymbolBook = SymbolBook(),
    feedback: KeyFeedback = KeyFeedback.None,
    /** パスワード管理アプリなどの候補。あれば、打っていない間の道具の代わりに出す */
    suggestions: (@Composable () -> Unit)? = null,
) {
    val height = keyHeight * settings.heightPercent / 100
    val hand = if (state.canFloat || state.isBarOnly) Hand.BOTH else settings.hand
    CompositionLocalProvider(
        LocalPressOrder provides remember { PressOrder() },
        LocalKeyFeedback provides feedback,
        LocalTyping provides settings,
    ) {
        Row(
            modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(horizontal = 2.dp, vertical = 2.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            if (hand == Hand.RIGHT) HandKeys(hand, onAction, height, Modifier.weight(HAND_SPACE))
            Column(Modifier.weight(1f)) { Keyboard(state, onAction, height, hand, symbols, suggestions) }
            if (hand == Hand.LEFT) HandKeys(hand, onAction, height, Modifier.weight(HAND_SPACE))
        }
    }
}

private const val HAND_SPACE = 0.2f

@Composable
private fun Keyboard(
    state: KeyboardUiState,
    onAction: (KeyAction) -> Unit,
    keyHeight: Dp,
    hand: Hand,
    symbols: SymbolBook,
    suggestions: (@Composable () -> Unit)?,
) {
    var expanded by remember(state.candidates.isEmpty()) { mutableStateOf(false) }
    var held by remember(state.candidates) { mutableStateOf<Int?>(null) }
    var showsSuggestions by remember(suggestions) { mutableStateOf(true) }
    val place = rememberSymbolPlace(state)
    val showsSymbols = state.pane == Pane.SYMBOLS && !state.isComposing
    // 一覧に替えても、キーボードの高さは変えない
    val height = keyHeight * state.rowsHeight
    /** タブレットの12キーの位置。ほかの配列なら null */
    val padHand = LocalTyping.current.hand.takeIf { state.isTablet && !state.isBarOnly && (state.isFlick || state.pane == Pane.NUMBERS) }
    val beside: @Composable (@Composable () -> Unit) -> Unit = { content -> if (padHand == null || showsSymbols) content() else BesideKana(padHand, content) }
    beside {
        CandidateBar(state, onAction, expanded, { expanded = it }, held, { held = it }) {
            when {
                showsSymbols -> SymbolGroups(symbols, place)
                suggestions != null && showsSuggestions -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { suggestions() }
                    BarButton(KeyIcon.CLOSE, "候補を閉じる") { showsSuggestions = false }
                }
                else -> Toolbar(state, hand, onAction)
            }
        }
    }
    when {
        expanded -> beside { CandidatePanel(state, { expanded = false; onAction(KeyAction.ChooseCandidate(it)) }, { held = it }, height) }
        state.pane == Pane.CLIPS && !state.isComposing -> ClipPanel(state, onAction, height)
        showsSymbols -> SymbolPanel(state, symbols, place, onAction, height)
        state.isBarOnly -> Unit
        padHand != null -> PlacedKeys(state, padHand, onAction, keyHeight)
        state.isFlick || state.pane == Pane.NUMBERS -> FlickKeyboard(state, onAction, keyHeight)
        else -> QwertyKeyboard(state, onAction, keyHeight)
    }
}
