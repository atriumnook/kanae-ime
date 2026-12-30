package app.kanae.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.dp
import kotlin.math.abs

private const val REPEAT_DELAY_MS = 400L
private const val REPEAT_INTERVAL_MS = 50L
internal val CURSOR_STEP = 14.dp
internal val CURSOR_LINE_STEP = 28.dp
internal val DELETE_STEP = 28.dp
internal val HALF_SPACE_SWIPE = 24.dp
internal const val CURSOR_HOLD_MS = 350L
/** 長押しのカーソル移動で、指がここまで端に寄ったら、離すまで動かし続ける */
private val EDGE = 34.dp
private const val EDGE_INTERVAL_MS = 90L

/** 空白の長押しで、カーソルを動かしている間のこと */
internal class CursorMode {
    var isMoving by mutableStateOf(false)
    /** キーボードの左右の端。[LayoutCoordinates.positionInRoot] と同じ数え方 */
    var left = 0f
    var right = 0f
}

internal val LocalCursorMode = staticCompositionLocalOf { CursorMode() }

/** 触れる範囲はマス全体、見た目はその内側。キーのすき間を押しても反応する。 */
@Composable
internal fun KeyCap(
    description: String,
    style: KeyStyle,
    pressed: Boolean,
    onClick: () -> Unit,
    gesture: Modifier,
    spokenActions: List<SpokenAction>,
    modifier: Modifier = Modifier,
    content: @Composable (contentColor: Color) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val cursor = LocalCursorMode.current
    val (background, foreground) = when {
        pressed -> colors.primary to colors.onPrimary
        style == KeyStyle.CHARACTER -> colors.surface to colors.onSurface
        style == KeyStyle.FUNCTION -> colors.secondaryContainer to colors.onSecondaryContainer
        else -> colors.primaryContainer to colors.onPrimaryContainer
    }
    Box(
        modifier
            .fillMaxSize()
            .then(gesture)
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
                onClick { onClick(); true }
                if (spokenActions.isNotEmpty()) customActions = spokenActions.map { CustomAccessibilityAction(it.name) { it.run(); true } }
            }
            .padding(LocalKeyGap.current)
            .alpha(if (cursor.isMoving) 0.12f else 1f)
            .clip(RoundedCornerShape(LocalTyping.current.radiusDp.dp))
            .background(background),
        contentAlignment = Alignment.Center,
    ) { content(foreground) }
}

/** 離したときに [onTap]。[repeats] なら押し続ける間くり返し、[onHold] があれば代わりにそれを1回だけ。[waits] は [PressOrder.press] を見る。 */
@Composable
internal fun TapKey(
    description: String,
    style: KeyStyle,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
    repeats: Boolean = false,
    waits: Boolean = false,
    sound: KeySound = KeySound.STANDARD,
    onHold: (() -> Unit)? = null,
    /** [onHold] の名前 */
    holdName: String? = null,
    content: @Composable (contentColor: Color) -> Unit,
) {
    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnHold by rememberUpdatedState(onHold)
    val feedback = LocalKeyFeedback.current
    PressKey(description, style, sound, onTap, modifier, repeats to waits, { content(it) }, onHold?.let { listOf(SpokenAction(spoken(holdName.orEmpty()), it)) }.orEmpty()) { down, order ->
        if (repeats) {
            order.press { }.cancel()
            repeatUntilUp(down) { currentOnTap() }
        } else {
            val press = order.press(waits) { currentOnTap() }
            try {
                val hold = currentOnHold
                val lift = if (hold == null) trackUntilUp(down) {} else withTimeoutOrNull(REPEAT_DELAY_MS) { trackUntilUp(down) {} }
                when {
                    lift != null -> if (lift.isUp) press.settle()
                    else -> {
                        // 次のキーに触れてもう入っていたら、何もしない
                        if (press.isOpen) { press.cancel(); feedback.step(); hold?.invoke() }
                        trackUntilUp(down) {}
                    }
                }
            } finally {
                press.cancel()
            }
        }
    }
}

@Composable
internal fun FlickKeyCap(
    key: FlickKey,
    onText: (String) -> Unit,
    modifier: Modifier = Modifier,
    /** 払って戻すか曲げると、濁点か小文字にする */
    marks: Boolean = false,
    content: @Composable (preview: String?, contentColor: Color) -> Unit,
) {
    var preview by remember { mutableStateOf<String?>(null) }
    val currentOnText by rememberUpdatedState(onText)
    // シフトで文字が変わっても、押している途中の指を落とさない
    val currentKey by rememberUpdatedState(key)
    val flickDp = LocalTyping.current.flickDp
    PressKey(
        key.center, KeyStyle.CHARACTER, KeySound.STANDARD, { onText(key.center) }, modifier, flickDp to marks, { content(preview, it) },
        key.spokenActions(onText) + if (marks && marked(key.center) != key.center) listOf(SpokenAction(spoken(marked(key.center))) { onText(marked(key.center)) }) else emptyList(),
    ) { down, order ->
        val trace = FlickTrace(flickDp.dp.toPx(), marks)
        var offset = Offset.Zero
        fun text() = trace.text(currentKey, offset.x, offset.y)
        val press = order.press { currentOnText(text()) }
        preview = text()
        try {
            val lift = trackUntilUp(down) {
                if (press.isOpen) {
                    offset = it
                    preview = text()
                }
            }
            if (lift.isUp) press.settle()
        } finally {
            press.cancel()
            preview = null
        }
    }
}

/**
 * タップで空白・変換、左右スワイプでカーソル移動、上スワイプで半角の空白。変換中の左右スワイプは、選ぶ文節を隣へ移す。
 * 長押しすると、離すまで上下左右にカーソルを動かせる。
 */
@Composable
internal fun SpaceKey(
    label: @Composable (Color) -> Unit,
    onAction: (KeyAction) -> Unit,
    isConverting: Boolean,
    modifier: Modifier = Modifier,
    style: KeyStyle = KeyStyle.CHARACTER,
) {
    val currentOnAction by rememberUpdatedState(onAction)
    val currentIsConverting by rememberUpdatedState(isConverting)
    val feedback = LocalKeyFeedback.current
    val swipes = if (isConverting) {
        listOf(SpokenAction("前の文節へ") { onAction(KeyAction.FocusSegment(false)) }, SpokenAction("次の文節へ") { onAction(KeyAction.FocusSegment(true)) })
    } else {
        listOf(
            SpokenAction("カーソルを左へ") { onAction(KeyAction.MoveCursor(Direction.LEFT)) },
            SpokenAction("カーソルを右へ") { onAction(KeyAction.MoveCursor(Direction.RIGHT)) },
        )
    }
    val cursor = LocalCursorMode.current
    var originX by remember { mutableFloatStateOf(0f) }
    DisposableEffect(cursor) { onDispose { cursor.isMoving = false } }
    PressKey(
        "空白", style, KeySound.SPACE, { onAction(KeyAction.Space) }, modifier.onGloballyPositioned { originX = it.positionInRoot().x }, Unit, label,
        swipes + SpokenAction("半角の空白") { onAction(KeyAction.Literal(" ")) },
    ) { down, order ->
        val converting = currentIsConverting
        val swipe = SpaceSwipe(CURSOR_STEP.toPx() * if (converting) 2 else 1)
        val press = order.press { currentOnAction(KeyAction.Space) }
        var last = Offset.Zero
        try {
            fun move(offset: Offset) {
                last = offset
                if (press.isOpen && -offset.y >= HALF_SPACE_SWIPE.toPx() && -offset.y > abs(offset.x)) {
                    press.cancel()
                    feedback.step()
                    currentOnAction(KeyAction.Literal(" "))
                    return
                }
                // 次のキーに触れて空白を入れたあとは、指が残っていてもカーソルを動かさない
                val delta = if (press.isOpen || swipe.hasMoved) swipe.update(offset.x) else 0
                if (delta != 0) {
                    press.cancel()
                    feedback.step()
                }
                val action = when {
                    converting -> KeyAction.FocusSegment(forward = delta > 0)
                    else -> KeyAction.MoveCursor(if (delta < 0) Direction.LEFT else Direction.RIGHT)
                }
                repeat(abs(delta)) { currentOnAction(action) }
            }
            // 端末が重いと、時間切れの知らせより先に、長押しになったあとの動きが届く。指が動いた時刻で分け、長押しの動きとして扱う
            var late: Offset? = null
            fun isLate() = currentEvent.changes.any { it.id == down.id && it.pressed && it.uptimeMillis - down.uptimeMillis >= CURSOR_HOLD_MS }
            var lift = withTimeoutOrNull(CURSOR_HOLD_MS) {
                trackUntil(down, { if (isLate()) late = it else move(it) }) { late != null }
            }
            // 早めに滑らせ始めていても、押し続けていれば同じ動きにする。文節を選んでいる途中なら、そのまま続ける
            val roams = press.isOpen || swipe.hasMoved && !converting
            if (lift == null) lift = if (!roams) {
                late?.let(::move)
                trackUntilUp(down, ::move)
            } else {
                // カーソルを動かす表示に替わったあとは、動かさずに離しても空白を入れない
                press.cancel()
                feedback.step()
                cursor.isMoving = true
                var isReading = !converting
                roam(down, last, late, { down.position.x + originX + it.x }, cursor) {
                    // 変換中なら、読みに戻してからその中を動く
                    if (!isReading) currentOnAction(KeyAction.BackToReading)
                    isReading = true
                    feedback.step()
                    currentOnAction(KeyAction.MoveCursor(it, staysInField = true))
                }
            }
            if (lift.isUp) press.settle()
        } finally {
            cursor.isMoving = false
            press.cancel()
        }
    }
}

/** 長押しのあと、離すまで [move] を呼ぶ。[start] は長押しになったときの指の位置、[late] はそのあとに届いた位置で、[xOf] は指の、画面での横の位置 */
private suspend fun AwaitPointerEventScope.roam(
    down: PointerInputChange, start: Offset, late: Offset?, xOf: (Offset) -> Float, cursor: CursorMode, move: (Direction) -> Unit,
): Lift {
    var finger = start
    // 最後にカーソルを動かした位置。指が震えても行き来せず、弓なりに滑らせても行が替わらないよう、1つ動かすたびに置き直す
    var from = start
    val step = CURSOR_STEP.toPx()
    val line = CURSOR_LINE_STEP.toPx()
    fun update(offset: Offset) {
        finger = offset
        while (true) {
            val by = offset - from
            when {
                abs(by.x) >= step -> {
                    move(if (by.x < 0) Direction.LEFT else Direction.RIGHT)
                    from = Offset(from.x + if (by.x < 0) -step else step, offset.y)
                }
                abs(by.y) >= line -> {
                    move(if (by.y < 0) Direction.UP else Direction.DOWN)
                    from = Offset(offset.x, from.y + if (by.y < 0) -line else line)
                }
                else -> return
            }
        }
    }
    late?.let(::update)
    // 空白キーは端の近くにあるので、その端へ向けて動かしたときだけ、端とみなす
    fun edge(): Direction? = when {
        finger.x - start.x >= step && xOf(finger) > cursor.right - EDGE.toPx() -> Direction.RIGHT
        start.x - finger.x >= step && xOf(finger) < cursor.left + EDGE.toPx() -> Direction.LEFT
        else -> null
    }
    var wait = REPEAT_DELAY_MS
    while (true) {
        var isUp: Lift? = null
        val before = edge()
        if (before == null) {
            // 端に来たら、いったん戻って数え始める
            isUp = trackUntil(down, ::update) { edge() != null }
            wait = REPEAT_DELAY_MS
        } else {
            val result = withTimeoutOrNull(wait) { trackUntil(down, ::update) { edge() != before } ?: LEFT_EDGE }
            when (result) {
                null -> { move(before); wait = EDGE_INTERVAL_MS }
                LEFT_EDGE -> wait = REPEAT_DELAY_MS
                else -> isUp = result
            }
        }
        if (isUp != null) return isUp
    }
}

/** 端を離れた */
private val LEFT_EDGE = Lift(isUp = false)

/** タップで1文字、押し続けるとくり返し、左へ滑らせると文節か単語をまとめて消す。右へ滑らせると、直前の確定を取り消す。 */
@Composable
internal fun BackspaceKey(onAction: (KeyAction) -> Unit, modifier: Modifier = Modifier) {
    val currentOnAction by rememberUpdatedState(onAction)
    val feedback = LocalKeyFeedback.current
    PressKey(
        DELETE_KEY, KeyStyle.FUNCTION, KeySound.DELETE, { onAction(KeyAction.Backspace) }, modifier, Unit,
        { KeyIconImage(KeyIcon.BACKSPACE, it) }, 
        listOf(SpokenAction("1語消す") { onAction(KeyAction.DeleteWord) }, SpokenAction("確定を取り消す") { onAction(KeyAction.UndoCommit) }),
    ) { down, order ->
        val step = DELETE_STEP.toPx()
        val press = order.press { currentOnAction(KeyAction.Backspace) }
        var words = 0
        fun swipe(offset: Offset) {
            if (press.isOpen && offset.x >= step) {
                press.cancel()
                feedback.step()
                currentOnAction(KeyAction.UndoCommit)
                return
            }
            val reached = (-offset.x / step).toInt()
            while (words < reached && (press.isOpen || words > 0)) {
                press.cancel()
                words++
                feedback.step()
                currentOnAction(KeyAction.DeleteWord)
            }
        }
        try {
            val lift = withTimeoutOrNull(REPEAT_DELAY_MS) { trackUntilUp(down, ::swipe) }
            when {
                lift != null -> if (lift.isUp) press.settle()
                press.isOpen -> { press.cancel(); repeatUntilUp(down, 0) { currentOnAction(KeyAction.Backspace) } }
                else -> trackUntilUp(down, ::swipe)
            }
        } finally {
            press.cancel()
        }
    }
}

/** 押している間は色を変え、押した手応えを返す。[gesture] は指が触れてから離れるまでを受け持つ。 */
@Composable
private fun PressKey(
    description: String,
    style: KeyStyle,
    sound: KeySound,
    onClick: () -> Unit,
    modifier: Modifier,
    restartOn: Any,
    content: @Composable (contentColor: Color) -> Unit,
    spokenActions: List<SpokenAction>,
    gesture: suspend AwaitPointerEventScope.(PointerInputChange, PressOrder) -> Unit,
) {
    var pressed by remember { mutableStateOf(false) }
    val order = LocalPressOrder.current
    val feedback = LocalKeyFeedback.current
    val input = Modifier.pointerInput(restartOn, order, feedback) {
        awaitPointerEventScope {
            var next: PointerInputChange? = null
            while (true) {
                val down = (next ?: awaitNewDown()).also { it.consume() }
                pressed = true
                feedback.press(sound)
                try {
                    gesture(down, order)
                } finally {
                    pressed = false
                }
                next = currentEvent.newDown()
            }
        }
    }
    KeyCap(description, style, pressed, onClick, input, spokenActions, modifier, content)
}

/**
 * 次に触れた指。前の指がまだ残っていてもよい。
 * 両手の親指で同じキーを続けて打つと、前の指を離す前に触れる。そのとき、前の指は [trackUntil] が離したことにしている
 */
private suspend fun AwaitPointerEventScope.awaitNewDown(): PointerInputChange {
    while (true) awaitPointerEvent().newDown()?.let { return it }
}

private fun PointerEvent.newDown() = changes.firstOrNull { it.changedToDown() }

private suspend fun AwaitPointerEventScope.repeatUntilUp(down: PointerInputChange, firstWait: Long = REPEAT_DELAY_MS, action: () -> Unit) {
    if (firstWait > 0) action()
    var wait = firstWait
    while (wait == 0L || withTimeoutOrNull(wait) { trackUntilUp(down) {} } == null) {
        action()
        wait = REPEAT_INTERVAL_MS
    }
}

/** 指を追うのが終わったわけ。[isUp] でなければ、ほかの操作に横取りされた */
internal class Lift(val isUp: Boolean)

/** 指が離れるまで追い、動くたびに、押した位置からの移動量を渡す。離した位置も渡す。 */
internal suspend fun AwaitPointerEventScope.trackUntilUp(down: PointerInputChange, onMove: (Offset) -> Unit): Lift =
    checkNotNull(trackUntil(down, onMove) { false })

/** 指が離れるか、[isDone] になるまで追う。[isDone] で終わったら null */
private suspend fun AwaitPointerEventScope.trackUntil(down: PointerInputChange, onMove: (Offset) -> Unit, isDone: () -> Boolean): Lift? {
    while (true) {
        val event = awaitPointerEvent()
        val change = event.changes.firstOrNull { it.id == down.id } ?: return Lift(isUp = false)
        // 同じキーに次の指が触れた。前の指は、離したことにする
        if (event.newDown() != null) return Lift(isUp = true)
        if (change.isConsumed) return Lift(isUp = false)
        val isUp = change.changedToUp()
        change.consume()
        onMove(change.position - down.position)
        if (isUp) return Lift(isUp = true)
        if (isDone()) return null
    }
}
