package app.kanae.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.zIndex
import kotlin.math.abs
import kotlin.math.roundToInt

/** 候補バーの1段の高さ。上が文節、下が候補 */
internal val BAR_ROW = 30.dp
private val CHIP = 28.dp
private val CHIP_SHAPE = RoundedCornerShape(8.dp)
/** 文節のすき間。ここが区切りで、触れる幅はもっと広い */
private val GAP = 4.dp
private val GAP_TOUCH = 24.dp
/** 指をこれだけ動かしたら、区切りを1文字動かす */
private val BOUNDARY_STEP = 16.dp
/** ここまでの動きは、引いたのではなく押したとみなす */
private val BOUNDARY_SLOP = 8.dp
private const val READING_CHARS = 24

/** 上の段。変換した文節を並べて区切りを直せるようにし、まだ変換していなければ読みを見せる。 */
@Composable
internal fun SegmentBar(state: KeyboardUiState, onAction: (KeyAction) -> Unit) = ExactTouch {
    Box(Modifier.fillMaxWidth().height(BAR_ROW)) {
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            // 文節の並びの下に敷くと、隠れたものとして読み上げから外れるので、左の余白に置く
            Spoken(state, Modifier.width(GAP).fillMaxHeight())
            val opened = state.openedSegment?.let(state.segments::getOrNull)
            when {
                opened != null -> OpenedSegment(state.openedSegment, opened.reading, onAction)
                state.segments.isNotEmpty() -> Segments(state, onAction)
                // 長い読みは、いま打っている末尾を見せる
                else -> Box(Modifier.weight(1f).clipToBounds().padding(start = 8.dp), contentAlignment = Alignment.CenterStart) {
                    Text(
                        state.reading.takeLast(READING_CHARS),
                        color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 1,
                    )
                }
            }
            if (state.segments.isEmpty() || state.status == ConversionStatus.BUILTIN) StatusLabel(state.status, Modifier.padding(horizontal = 12.dp))
            if (state.canUndoSegments) BarButton(KeyIcon.UNDO, "1つ前に戻す", height = BAR_ROW) { onAction(KeyAction.UndoSegments) }
        }
    }
}

/**
 * 触れる範囲を、置いた大きさのままにする。
 *
 * 初めの設定では48dpまで広がり、1文字の文節が両どなりの区切りに隠れて、読み上げから外れる。
 */
@Composable
private fun ExactTouch(content: @Composable () -> Unit) {
    val base = LocalViewConfiguration.current
    val exact = remember(base) {
        object : ViewConfiguration by base {
            override val minimumTouchTargetSize = DpSize.Zero
        }
    }
    CompositionLocalProvider(LocalViewConfiguration provides exact, content = content)
}

@Composable
internal fun StatusLabel(status: ConversionStatus?, modifier: Modifier) {
    if (status == null) return
    val color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
    Text(status.label, modifier, color = color, fontSize = 10.sp, fontWeight = FontWeight.Medium, lineHeight = 14.sp, maxLines = 1)
}

/** 読み上げでは、選ぶ候補が替わるたびに声に出す。選んでいない間は、変換の様子を読める */
@Composable
private fun Spoken(state: KeyboardUiState, modifier: Modifier) {
    val chosen = state.selected?.let { index -> state.candidates.getOrNull(index)?.let { "${it.text}、${index + 1}番目" } }
    val text = chosen ?: state.status?.label.orEmpty()
    Box(if (text.isEmpty()) modifier else modifier.semantics { contentDescription = text; if (chosen != null) liveRegion = LiveRegionMode.Polite })
}

@Composable
private fun RowScope.Segments(state: KeyboardUiState, onAction: (KeyAction) -> Unit) {
    val scroll = rememberScrollState()
    LaunchedEffect(state.segments, state.focusedSegment, scroll.maxValue) {
        // 打っている間は末尾、文節を選んでいる間はその文節を見せる
        if (state.focusedSegment == null) scroll.scrollTo(scroll.maxValue)
    }
    Row(Modifier.weight(1f).fillMaxHeight().horizontalScroll(scroll).padding(end = GAP), verticalAlignment = Alignment.CenterVertically) {
        state.segments.forEachIndexed { index, segment ->
            if (index > 0) Boundary(state, index - 1, onAction)
            SegmentChip(segment, index == state.focusedSegment, { onAction(KeyAction.FocusSegmentAt(index)) }) { onAction(KeyAction.OpenSegment(index)) }
        }
    }
}

internal fun ColorScheme.segment() = surface.copy(alpha = if (surfaceVariant == Color.Black) 0.8f else 0.55f)

/** 押すとその文節の候補を出し、長押しすると1文字ずつ開く */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SegmentChip(segment: SegmentItem, isFocused: Boolean, onTap: () -> Unit, onOpen: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val (background, color) = if (isFocused) colors.chosen() else colors.segment() to colors.onSurfaceVariant
    val feedback = LocalKeyFeedback.current
    val requester = remember { BringIntoViewRequester() }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val margin = with(LocalDensity.current) { 24.dp.toPx() }
    if (isFocused) LaunchedEffect(size) {
        withFrameNanos {}
        requester.bringIntoView(Rect(-margin, 0f, size.width + margin, size.height.toFloat()))
    }
    Column(
        Modifier
            .bringIntoViewRequester(requester)
            .onSizeChanged { size = it }
            .height(CHIP)
            .clip(CHIP_SHAPE)
            .background(background)
            .combinedClickable(
                role = Role.Button,
                onLongClickLabel = "1文字ずつ開く",
                onLongClick = if (segment.reading.length > 1) ({ feedback.step(); onOpen() }) else null,
            ) { feedback.press(KeySound.STANDARD); onTap() }
            .semantics { contentDescription = "文節 ${segment.text}"; selected = isFocused }
            .defaultMinSize(minWidth = 40.dp)
            .padding(horizontal = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val reading = if (segment.text == segment.reading) "" else segment.reading
        // 書体は枠の下寄りに描かれるので、下が欠けないように上げる
        Text(reading, Modifier.height(10.dp).offset(y = (-0.5).dp).clearAndSetSemantics {}, color = color.copy(alpha = 0.8f), fontSize = 9.sp, lineHeight = 10.sp, maxLines = 1, softWrap = false)
        Text(segment.text, Modifier.offset(y = (-2).dp).clearAndSetSemantics {}, color = color, fontSize = 16.sp, lineHeight = 18.sp, maxLines = 1, softWrap = false)
    }
}

/** 触れる範囲を [touch] に広げ、並びの中では [width] だけを占める。両どなりより上に置く */
private fun Modifier.between(width: Dp, touch: Dp) = zIndex(1f).layout { measurable, _ ->
    val placeable = measurable.measure(Constraints.fixed(touch.roundToPx(), BAR_ROW.roundToPx()))
    val taken = width.roundToPx()
    layout(taken, placeable.height) { placeable.place((taken - placeable.width) / 2, 0) }
}

/** [index] 番目と次の文節の区切り。押すとつなぎ、左右に引くと動かす。離すまで文節は変えず、結果だけを見せる。 */
@Composable
private fun Boundary(state: KeyboardUiState, index: Int, onAction: (KeyAction) -> Unit) {
    val left = state.segments[index].reading
    val right = state.segments[index + 1].reading
    val size = left.length
    val sizes = 1 until size + right.length
    val currentOnAction by rememberUpdatedState(onAction)
    val feedback = LocalKeyFeedback.current
    var pressed by remember { mutableStateOf(false) }
    val gesture = Modifier.pointerInput(index, left, right, feedback) {
        val step = BOUNDARY_STEP.toPx()
        val slop = BOUNDARY_SLOP.toPx()
        awaitEachGesture {
            val down = awaitFirstDown().also { it.consume() }
            var shown: Int? = null
            pressed = true
            feedback.press(KeySound.STANDARD)
            val lift = try {
                trackUntilUp(down) { offset ->
                    val next = (size + (offset.x / step).roundToInt()).coerceIn(sizes)
                    if (next == shown || shown == null && abs(offset.x) < slop) return@trackUntilUp
                    if (next != (shown ?: size)) feedback.step()
                    shown = next
                    currentOnAction(KeyAction.PreviewBoundary(index, next))
                }
            } finally {
                pressed = false
            }
            val moved = shown
            currentOnAction(
                when {
                    !lift.isUp || moved == size -> KeyAction.KeepBoundary
                    moved == null -> KeyAction.JoinSegments(index)
                    else -> KeyAction.MoveBoundary(index, moved)
                },
            )
        }
    }
    Box(
        Modifier.between(GAP, GAP_TOUCH).then(gesture).semantics {
            contentDescription = "「$left」と「$right」の区切り。押すとつなぐ、左右で動かす"
            role = Role.Button
            onClick { onAction(KeyAction.JoinSegments(index)); true }
            customActions = listOf("左へ動かす" to size - 1, "右へ動かす" to size + 1).filter { it.second in sizes }.map { (name, to) ->
                CustomAccessibilityAction(name) { onAction(KeyAction.MoveBoundary(index, to)); true }
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        if (pressed) Box(Modifier.size(width = 4.dp, height = CHIP).clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.primary))
        state.preview?.takeIf { it.index == index }?.let { MovedBoundary(it, state.isFloating) }
    }
}

/** 指で隠れないよう、キーボードの上に浮かせて見せる */
@Composable
private fun MovedBoundary(preview: BoundaryPreview, isFloating: Boolean) {
    val colors = MaterialTheme.colorScheme
    val lift = with(LocalDensity.current) { 8.dp.roundToPx() }
    val place = remember(lift, isFloating) { AboveBar(lift, isFloating) }
    // キーボードのウィンドウの外に出す
    Popup(place, properties = PopupProperties(clippingEnabled = false)) {
        Column(
            Modifier
                .padding(horizontal = 8.dp)
                .widthIn(max = 380.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(colors.surface)
                .border(1.dp, colors.outline, RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Split(preview.left.reading, preview.right.reading, 22, 13.sp, 18.sp, colors.onSurfaceVariant)
            Split(preview.left.text, preview.right.text, 15, 20.sp, 28.sp, colors.onSurface)
        }
    }
}

/** 区切りに縦棒を入れて1行に並べる。[room] 文字に収まらなければ、区切りから遠い側を省く */
@Composable
private fun Split(left: String, right: String, room: Int, size: TextUnit, line: TextUnit, color: Color) {
    val height = with(LocalDensity.current) { line.toDp() }
    Row(Modifier.fillMaxWidth(), Arrangement.Center, Alignment.CenterVertically) {
        @Composable
        fun part(text: String) = Text(text, color = color, fontSize = size, lineHeight = line, maxLines = 1, softWrap = false)
        part(left.takeLast(maxOf(room / 2, room - right.length)))
        Box(Modifier.padding(horizontal = 3.dp).width(2.dp).height(height).padding(vertical = 2.dp).background(MaterialTheme.colorScheme.primary))
        part(right.take(maxOf(room / 2, room - left.length)))
    }
}

private class AboveBar(private val lift: Int, private val isFloating: Boolean) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val x = (anchorBounds.center.x - popupContentSize.width / 2).coerceIn(0, maxOf(0, windowSize.width - popupContentSize.width))
        val y = anchorBounds.top - popupContentSize.height - lift
        // 浮かせている間のウィンドウは画面全体なので、上の端で切れないようにする
        return IntOffset(x, if (isFloating) maxOf(0, y) else y)
    }
}

/** 文節を1文字ずつ開いたところ。字と字の間を押すと、そこで分ける。 */
@Composable
private fun RowScope.OpenedSegment(index: Int, reading: String, onAction: (KeyAction) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val feedback = LocalKeyFeedback.current
    BarButton(KeyIcon.LEFT, "分けるのをやめる", height = BAR_ROW) { onAction(KeyAction.CloseSegment) }
    Row(Modifier.weight(1f).fillMaxHeight().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
        reading.forEachIndexed { at, char ->
            if (at > 0) Box(
                Modifier
                    .between(0.dp, 32.dp)
                    .clickable(role = Role.Button) { feedback.press(KeySound.STANDARD); onAction(KeyAction.SplitSegment(index, at)) }
                    .semantics { contentDescription = "「${reading.take(at)}」と「${reading.drop(at)}」に分ける" },
            )
            Box(
                Modifier
                    .padding(horizontal = 2.dp)
                    .size(CHIP)
                    .clip(RoundedCornerShape(6.dp))
                    .background(colors.segment())
                    .clearAndSetSemantics {},
                contentAlignment = Alignment.Center,
            ) { Text("$char", color = colors.onSurfaceVariant, fontSize = 18.sp, lineHeight = 24.sp, maxLines = 1) }
        }
    }
}
