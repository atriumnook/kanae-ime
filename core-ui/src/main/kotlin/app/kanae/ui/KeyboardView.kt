package app.kanae.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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
        LocalCursorMode provides remember { CursorMode() },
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
            Column(Modifier.weight(1f)) { Keyboard(state, onAction, height, symbols, suggestions) }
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
    symbols: SymbolBook,
    suggestions: (@Composable () -> Unit)?,
) {
    var expanded by remember(state.candidates.isEmpty()) { mutableStateOf(false) }
    var held by remember(state.candidates) { mutableStateOf<Int?>(null) }
    var showsSuggestions by remember(suggestions) { mutableStateOf(true) }
    // 字を打つか、ほかの操作をしたら、ツールを閉じて候補に戻す。変換中に候補が届いただけでは閉じない
    val typed = if (state.isComposing) null else state.candidates
    val tools = remember(state.reading, state.focusedSegment, typed, state.pane, state.layout, state.field) { ToolsState() }
    val isTyping = state.isComposing || state.candidates.isNotEmpty()
    val place = rememberSymbolPlace(state)
    val showsSymbols = state.pane == Pane.SYMBOLS && !state.isComposing
    val settings = LocalTyping.current
    // 一覧に替えても、キーボードの高さは変えない
    val rowHeight = if (state.isTabletPad) padRow(settings.tabletHold) * settings.heightPercent / 100 else keyHeight
    val height = rowHeight * state.rowsHeight
    // 両手で持つときは、握った手が触れる端に候補も置かない
    val inset = Modifier.padding(horizontal = if (state.isTabletPad && settings.tabletHold) HOLD_MARGIN else 0.dp)
    Row(inset) {
        if (!isTyping || settings.menuWhileTyping) MenuButton(tools, isTyping)
        Box(Modifier.weight(1f)) {
            CandidateBar(state, onAction, expanded, { expanded = it }, held, { held = it }, tools.isPeeking) {
                when {
                    isTyping || tools.isOpen -> Toolbar(state, tools, isTyping, onAction)
                    showsSymbols -> SymbolGroups(symbols, place)
                    suggestions != null && showsSuggestions -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { suggestions() }
                        BarButton(KeyIcon.CLOSE, "候補を閉じる") { showsSuggestions = false }
                    }
                    else -> Toolbar(state, tools, isTyping, onAction)
                }
            }
        }
    }
    val cursor = LocalCursorMode.current
    Box(Modifier.onGloballyPositioned { cursor.left = it.positionInRoot().x; cursor.right = cursor.left + it.size.width }, Alignment.Center) {
        when {
            tools.isOpen -> ToolPanel(state, tools, onAction, height)
            expanded -> Box(inset) { CandidatePanel(state, { expanded = false; onAction(KeyAction.ChooseCandidate(it)) }, { held = it }, height) }
            state.pane == Pane.CLIPS && !state.isComposing -> ClipPanel(state, onAction, height)
            showsSymbols -> SymbolPanel(state, symbols, place, onAction, height)
            state.isBarOnly -> Unit
            state.isTabletPad -> TabletPad(state, onAction, rowHeight)
            state.isFlick || state.pane == Pane.NUMBERS -> FlickKeyboard(state, onAction, keyHeight)
            else -> QwertyKeyboard(state, onAction, keyHeight)
        }
        if (cursor.isMoving) Text("指を動かすとカーソルが動く", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 15.sp)
    }
}
