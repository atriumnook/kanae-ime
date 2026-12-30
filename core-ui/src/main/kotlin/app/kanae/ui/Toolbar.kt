package app.kanae.ui

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal const val SYMBOLS_KEY = "絵文字・顔文字・記号"
internal const val CLIPS_KEY = "クリップボードと定型文"
internal val MENU_WIDTH = 44.dp

/** ツールバーと、その一覧の開き具合。文字を打つと、初めの状態に戻す */
internal class ToolsState {
    /** 打っている途中で、候補の代わりにツールバーを出している */
    var isPeeking by mutableStateOf(false)
    var isOpen by mutableStateOf(false)
        private set
    var isArranging by mutableStateOf(false)
        private set
    var picked by mutableStateOf<PickedTool?>(null)
        private set

    fun toggle() { isOpen = !isOpen; isArranging = false; picked = null }
    fun toggleArranging() { isArranging = !isArranging; picked = null }
    fun close() { isPeeking = false; isOpen = false; isArranging = false; picked = null }

    /** 並べ替え中に1つ押した。2つめで入れ替わるなら、新しい並びを返す */
    fun pick(tool: Tool, inBar: Boolean, tools: List<Tool>): List<Tool>? {
        val first = picked
        val isSecond = first != null && first.tool != tool && (first.inBar || inBar)
        picked = when {
            isSecond || first == PickedTool(tool, inBar) -> null
            else -> PickedTool(tool, inBar)
        }
        if (first == null || !isSecond) return null
        return if (first.inBar) tools.placing(first.tool, tool) else tools.placing(tool, first.tool)
    }
}

/** 左端に固定するボタン。打っている間も同じ場所に出し、押すと候補の行がツールバーに替わる */
@Composable
internal fun MenuButton(tools: ToolsState, isTyping: Boolean) {
    val colors = MaterialTheme.colorScheme
    val feedback = LocalKeyFeedback.current
    val touches = remember { MutableInteractionSource() }
    val showsCandidates = isTyping && !tools.isPeeking
    val (background, color) = when {
        tools.isOpen -> colors.chosen()
        showsCandidates -> colors.pill() to colors.onSurfaceVariant
        else -> Color.Transparent to colors.onSurfaceVariant
    }
    Box(
        Modifier
            .size(MENU_WIDTH, BAR_ROW * 2)
            // 触れる範囲は広く、押した印は丸の中だけに出す
            .clickable(touches, indication = null, role = Role.Button) {
                feedback.press(KeySound.STANDARD)
                if (showsCandidates) tools.isPeeking = true else tools.toggle()
            }
            .semantics { contentDescription = if (showsCandidates) "ツールバーを出す" else if (tools.isOpen) "ツールの一覧を閉じる" else "ツールの一覧" },
        Alignment.Center,
    ) {
        Box(Modifier.size(36.dp).clip(PILL).background(background).indication(touches, LocalIndication.current), Alignment.Center) { KeyIconImage(KeyIcon.MENU, color) }
    }
}

private val PILL = RoundedCornerShape(50)
/** ボタンをまとめる面の色。文節の背景と同じ */
private fun ColorScheme.pill() = segment()

/** よく使うものを1つの面にまとめ、設定だけを離して右端に置く。打っている途中なら、設定の代わりに候補へ戻るボタンを出す */
@Composable
internal fun Toolbar(state: KeyboardUiState, tools: ToolsState, isTyping: Boolean, onAction: (KeyAction) -> Unit) {
    val settings = LocalTyping.current
    val pinned = settings.toolsFor(state)
    val height = if (isTyping) BAR_ROW else 36.dp
    val press: (KeyAction) -> Unit = { tools.close(); onAction(it) }
    // 横に広いタブレットでは中央に、両手で持つときは親指の届く右側に寄せる。スマートフォンは幅いっぱいに広げる
    val fills = !state.isTablet
    val isHeld = state.layout == KeyboardLayout.SPLIT_QWERTY || state.isTabletPad && settings.tabletHold
    val base = MaterialTheme.colorScheme.pill()
    val outline = MaterialTheme.colorScheme.primary

    @Composable
    fun RowScope.button(icon: KeyIcon, description: String, isOn: Boolean? = null, isPicked: Boolean = false, onClick: () -> Unit) =
        ToolButton(icon, description, isOn, isPicked, height, if (fills) Modifier.weight(1f) else Modifier.width(if (isHeld) 52.dp else 68.dp), onClick)

    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        // 左のメニューと右の設定の幅が違っても、画面の中央に来るようにする
        if (!fills) Spacer(Modifier.weight(1f))
        Row(
            (if (fills) Modifier.weight(1f) else Modifier)
                .height(height).clip(PILL).background(base)
                .then(if (tools.isArranging) Modifier.border(1.5.dp, outline, PILL) else Modifier)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // キーがないと、いまの言語も切り替え方も見えない
            if (state.isBarOnly && !state.isDirectInput) {
                BarButton(LANGUAGE_KEY, { press(KeyAction.ToggleLanguage) }, height) {
                    Text(if (state.isJapanese) "あ" else "A", color = it, fontSize = 17.sp, fontWeight = FontWeight.Medium)
                }
            }
            for (tool in pinned) {
                val item = state.itemOf(tool, settings) ?: continue
                button(item.icon, item.description, item.isOn.takeUnless { tools.isArranging }, tools.picked == PickedTool(tool, true)) {
                    if (tools.isArranging) tools.pick(tool, true, pinned)?.let { onAction(KeyAction.SetTools(it)) } else press(item.action)
                }
            }
            if (state.hasHardware) {
                button(KeyIcon.QWERTY, if (state.isBarOnly) "画面のキーを出す" else "画面のキーをしまう", !state.isBarOnly) { press(KeyAction.ToggleKeys) }
            }
            // そのときだけ使えるもの。12キーには「確定を取り消す」のキーがある
            if (state.hasSelection) {
                button(KeyIcon.ADD_WORD, "選んだ語を単語登録") { press(KeyAction.RegisterWord) }
                button(KeyIcon.RECONVERT, "選んだ所を変換し直す") { press(KeyAction.Reconvert) }
            } else if (state.canUndoCommit && !state.hasUndoKey) {
                button(KeyIcon.UNDO, "確定を取り消す") { press(KeyAction.UndoCommit) }
            }
        }
        if (!fills && !isHeld) Spacer(Modifier.weight(1f))
        if (isTyping) BarButton(KeyIcon.LEFT, "候補に戻る", height = height) { tools.close() }
        else BarButton(KeyIcon.SETTINGS, "Kanaeの設定") { press(KeyAction.OpenSettings) }
    }
}

@Composable
private fun ToolButton(
    icon: KeyIcon, description: String, isOn: Boolean?, isPicked: Boolean, height: Dp, modifier: Modifier, onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val feedback = LocalKeyFeedback.current
    val (background, color) = if (isPicked || isOn == true) colors.chosen() else Color.Transparent to colors.onSurfaceVariant
    Box(
        modifier
            .height(height)
            .clip(PILL)
            .clickable(role = Role.Button) { feedback.press(KeySound.STANDARD); onClick() }
            .semantics { contentDescription = description; if (isOn != null) selected = isOn },
        Alignment.Center,
    ) {
        Box(Modifier.size(40.dp, height - 6.dp).clip(PILL).background(background), Alignment.Center) { KeyIconImage(icon, color) }
    }
}

/** キーの代わりに、使えるツールを名前付きで並べる */
@Composable
internal fun ToolPanel(state: KeyboardUiState, tools: ToolsState, onAction: (KeyAction) -> Unit, height: Dp) {
    val settings = LocalTyping.current
    val pinned = settings.toolsFor(state)
    val items: List<Pair<Tool?, ToolItem>> = Tool.entries.sortedBy { pinned.indexOf(it).let { at -> if (at < 0) Tool.entries.size else at } }
        .mapNotNull { tool -> state.itemOf(tool, settings)?.let { tool to it } }
    Box(Modifier.fillMaxWidth().height(height), Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 640.dp).verticalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 2.dp)) {
            Row(Modifier.fillMaxWidth().height(36.dp).padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                val guide = when {
                    !tools.isArranging -> "ツール"
                    tools.picked == null -> "入れ替えたいものを押す"
                    tools.picked?.inBar == true -> "代わりに置くものを押す"
                    else -> "上のどこに置くかを押す"
                }
                Text(guide, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 1)
                ArrangeButton(tools)
            }
            // 設定は右端に固定なので、並べ替えには出さない
            val tiles = if (tools.isArranging) items else items + (null to ToolItem("設定", "設定", KeyIcon.SETTINGS, action = KeyAction.OpenSettings))
            tiles.chunked(TILE_COLUMNS).forEach { row ->
                Row(Modifier.fillMaxWidth()) {
                    for ((tool, item) in row) {
                        val isPicked = tool != null && tools.picked == PickedTool(tool, false)
                        Tile(item.label, item.icon, item.isOn.takeUnless { tools.isArranging }, isPicked, Modifier.weight(1f)) {
                            if (!tools.isArranging) { tools.close(); onAction(item.action) }
                            else if (tool != null) tools.pick(tool, false, pinned)?.let { onAction(KeyAction.SetTools(it)) }
                        }
                    }
                    if (row.size < TILE_COLUMNS) Spacer(Modifier.weight((TILE_COLUMNS - row.size).toFloat()))
                }
            }
        }
    }
}

private const val TILE_COLUMNS = 4

@Composable
private fun ArrangeButton(tools: ToolsState) {
    val colors = MaterialTheme.colorScheme
    val feedback = LocalKeyFeedback.current
    val (background, color) = if (tools.isArranging) colors.chosen() else Color.Transparent to colors.primary
    Box(
        Modifier
            .fillMaxHeight().clip(PILL).background(background)
            .clickable(role = Role.Button) { feedback.press(KeySound.STANDARD); tools.toggleArranging() }
            .padding(horizontal = 14.dp),
        Alignment.Center,
    ) { Text(if (tools.isArranging) "完了" else "並べ替え", color = color, fontSize = 13.sp, fontWeight = FontWeight.Medium, lineHeight = 18.sp, maxLines = 1) }
}

@Composable
private fun Tile(label: String, icon: KeyIcon, isOn: Boolean?, isPicked: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val feedback = LocalKeyFeedback.current
    val shape = RoundedCornerShape(14.dp)
    val (background, color) = if (isOn == true) colors.chosen() else colors.surface to colors.onSurface
    Column(
        modifier
            .padding(3.dp)
            .height(76.dp)
            .clip(shape)
            .background(background)
            .then(if (isPicked) Modifier.border(2.dp, colors.primary, shape) else Modifier)
            .clickable(role = Role.Button) { feedback.press(KeySound.STANDARD); onClick() }
            .semantics(mergeDescendants = true) { if (isOn != null) selected = isOn },
        Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
        Alignment.CenterHorizontally,
    ) {
        KeyIconImage(icon, color)
        // 幅360dpの画面でも「クリップボード」が1行に入る大きさ
        Text(label, color = color, fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1, softWrap = false)
    }
}

/** 片手で使うときに、空いた側に出す */
@Composable
internal fun HandKeys(hand: Hand, onAction: (KeyAction) -> Unit, keyHeight: Dp, modifier: Modifier) {
    Column(modifier) {
        val (icon, other) = if (hand == Hand.RIGHT) KeyIcon.LEFT to Hand.LEFT else KeyIcon.RIGHT to Hand.RIGHT
        val move = if (other == Hand.LEFT) "左へ寄せる" else "右へ寄せる"
        TapKey(move, KeyStyle.FUNCTION, { onAction(KeyAction.SetHand(other)) }, Modifier.height(keyHeight * 2), waits = true) { KeyIconImage(icon, it) }
        TapKey("両手の幅に戻す", KeyStyle.FUNCTION, { onAction(KeyAction.SetHand(Hand.BOTH)) }, Modifier.height(keyHeight), waits = true) {
            KeyIconImage(KeyIcon.EXPAND, it)
        }
        Spacer(Modifier.height(4.dp))
    }
}
