package app.kanae.ui

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * 記号のキーの絵。文字で書くと書体にない字が端末のフォントで補われ、
 * 色つきの絵文字になったり端末ごとに形が変わったりするので、単色の線で描く。
 */
enum class KeyIcon(internal val image: ImageVector) {
    GLOBE(drawn("M3.5 12a8.5 8.5 0 0 1 17 0a8.5 8.5 0 0 1 -17 0zM3.5 12H20.5M12 3.5C9.6 5.8 8.3 8.8 8.3 12S9.6 18.2 12 20.5C14.4 18.2 15.7 15.2 15.7 12S14.4 5.8 12 3.5z")),
    BACKSPACE(drawn("M9.3 5.5H18.5A2.5 2.5 0 0 1 21 8V16A2.5 2.5 0 0 1 18.5 18.5H9.3A2.5 2.5 0 0 1 7.4 17.6L3.5 13A1.5 1.5 0 0 1 3.5 11L7.4 6.4A2.5 2.5 0 0 1 9.3 5.5zM11.8 9.6L16.6 14.4M16.6 9.6L11.8 14.4")),
    ENTER(drawn("M19.5 6V10.5A3 3 0 0 1 16.5 13.5H4.8M8.8 9.5L4.8 13.5L8.8 17.5")),
    SHIFT(
        icon {
            moveTo(12f, 4f); lineTo(4.5f, 12f); horizontalLineTo(8.5f); verticalLineTo(19f)
            horizontalLineTo(15.5f); verticalLineTo(12f); horizontalLineTo(19.5f); close()
        },
    ),

    /** QWERTY へ */
    QWERTY(drawn("M5 5.5h14a2.5 2.5 0 0 1 2.5 2.5v8a2.5 2.5 0 0 1 -2.5 2.5h-14a2.5 2.5 0 0 1 -2.5 -2.5v-8a2.5 2.5 0 0 1 2.5 -2.5zM7 10h.01M10.35 10h.01M13.65 10h.01M17 10h.01M9 14.5H15")),

    /** 左右に分けた QWERTY */
    SPLIT(drawn("M5 5.5h2.5a2.5 2.5 0 0 1 2.5 2.5v8a2.5 2.5 0 0 1 -2.5 2.5h-2.5a2.5 2.5 0 0 1 -2.5 -2.5v-8a2.5 2.5 0 0 1 2.5 -2.5zM16.5 5.5h2.5a2.5 2.5 0 0 1 2.5 2.5v8a2.5 2.5 0 0 1 -2.5 2.5h-2.5a2.5 2.5 0 0 1 -2.5 -2.5v-8a2.5 2.5 0 0 1 2.5 -2.5z")),

    /** 12キーへ */
    TWELVE_KEYS(drawn(24f, 24f, "M7 5h.01M12 5h.01M17 5h.01M7 9.67h.01M12 9.67h.01M17 9.67h.01M7 14.33h.01M12 14.33h.01M17 14.33h.01M7 19h.01M12 19h.01M17 19h.01" to 2.2f)),
    SHIFT_LOCK(
        icon {
            moveTo(12f, 2.5f); lineTo(4.5f, 10.5f); horizontalLineTo(8.5f); verticalLineTo(16f)
            horizontalLineTo(15.5f); verticalLineTo(10.5f); horizontalLineTo(19.5f); close()
            moveTo(7f, 20.5f); horizontalLineTo(17f)
        },
    ),
    /** 浮かせる */
    FLOAT(drawn("M3 9V7A2.5 2.5 0 0 1 5.5 4.5H18.5A2.5 2.5 0 0 1 21 7V16.5A2.5 2.5 0 0 1 18.5 19H16.5M5 12h6a2 2 0 0 1 2 2v3.5a2 2 0 0 1 -2 2h-6a2 2 0 0 1 -2 -2v-3.5a2 2 0 0 1 2 -2z")),
    ARROWS(
        icon {
            moveTo(12f, 3f); verticalLineTo(21f)
            moveTo(3f, 12f); horizontalLineTo(21f)
            moveTo(9.5f, 5.5f); lineTo(12f, 3f); lineTo(14.5f, 5.5f)
            moveTo(9.5f, 18.5f); lineTo(12f, 21f); lineTo(14.5f, 18.5f)
            moveTo(5.5f, 9.5f); lineTo(3f, 12f); lineTo(5.5f, 14.5f)
            moveTo(18.5f, 9.5f); lineTo(21f, 12f); lineTo(18.5f, 14.5f)
        },
    ),
    EMOJI(
        icon {
            circle(12f, 12f, 8.5f)
            dot(9f, 10f); dot(15f, 10f)
            moveTo(8f, 14f); curveTo(9.5f, 17f, 14.5f, 17f, 16f, 14f)
        },
    ),
    RECENT(
        icon {
            circle(12f, 12f, 8.5f)
            moveTo(12f, 7f); verticalLineTo(12f); lineTo(15.5f, 14f)
        },
    ),
    SETTINGS(drawn("M3.5 8H12.6M12.6 8a2.4 2.4 0 0 1 4.8 0a2.4 2.4 0 0 1 -4.8 0zM17.4 8H20.5M3.5 16H6.6M6.6 16a2.4 2.4 0 0 1 4.8 0a2.4 2.4 0 0 1 -4.8 0zM11.4 16H20.5")),

    /** 右に寄せたキーボード */
    ONE_HAND(drawn("M13 5.5h5.5a2.5 2.5 0 0 1 2.5 2.5v8a2.5 2.5 0 0 1 -2.5 2.5h-5.5a2.5 2.5 0 0 1 -2.5 -2.5v-8a2.5 2.5 0 0 1 2.5 -2.5zM14 10h.01M14 14h.01M17.5 10h.01M17.5 14h.01M2.8 12H7.2M5 9.8L7.2 12L5 14.2")),
    /** 両手の幅へ広げる */
    EXPAND(
        icon {
            moveTo(3f, 12f); horizontalLineTo(21f)
            moveTo(7f, 8f); lineTo(3f, 12f); lineTo(7f, 16f)
            moveTo(17f, 8f); lineTo(21f, 12f); lineTo(17f, 16f)
        },
    ),
    UNDO(drawn("M8.2 5.3L4.5 9L8.2 12.7M4.5 9H14.2A5.2 5.2 0 0 1 14.2 19.4H9")),
    /** 変換し直す */
    RECONVERT(
        icon {
            moveTo(19.5f, 12f); arcToRelative(7.5f, 7.5f, 0f, true, true, -2.2f, -5.3f)
            moveTo(18f, 2.8f); verticalLineTo(7f); horizontalLineTo(13.8f)
        },
    ),
    /** 単語の登録 */
    ADD_WORD(
        icon {
            moveTo(5f, 3.5f); horizontalLineTo(19f); verticalLineTo(20.5f); horizontalLineTo(7f)
            arcToRelative(2f, 2f, 0f, false, true, -2f, -2f); close()
            moveTo(12.5f, 8f); verticalLineTo(15f)
            moveTo(9f, 11.5f); horizontalLineTo(16f)
        },
    ),
    /** コピーした文と定型文 */
    CLIP(drawn("M8.5 5H7.5A2.5 2.5 0 0 0 5 7.5V18A2.5 2.5 0 0 0 7.5 20.5H16.5A2.5 2.5 0 0 0 19 18V7.5A2.5 2.5 0 0 0 16.5 5H15.5M9.9 3.5h4.2a1.4 1.4 0 0 1 1.4 1.4v0.2a1.4 1.4 0 0 1 -1.4 1.4h-4.2a1.4 1.4 0 0 1 -1.4 -1.4v-0.2a1.4 1.4 0 0 1 1.4 -1.4zM9 11.5H15M9 15.5H12.5")),
    /** 残しておく */
    PIN(
        icon {
            moveTo(8f, 3.5f); horizontalLineTo(16f)
            moveTo(9.5f, 3.5f); verticalLineTo(10f); lineTo(6.5f, 14f); horizontalLineTo(17.5f); lineTo(14.5f, 10f); verticalLineTo(3.5f)
            moveTo(12f, 14f); verticalLineTo(20.5f)
        },
    ),
    /** ツールの一覧 */
    MENU(drawn("M5.8 4h2.9a1.8 1.8 0 0 1 1.8 1.8v2.9a1.8 1.8 0 0 1 -1.8 1.8h-2.9a1.8 1.8 0 0 1 -1.8 -1.8v-2.9a1.8 1.8 0 0 1 1.8 -1.8zM15.3 4h2.9a1.8 1.8 0 0 1 1.8 1.8v2.9a1.8 1.8 0 0 1 -1.8 1.8h-2.9a1.8 1.8 0 0 1 -1.8 -1.8v-2.9a1.8 1.8 0 0 1 1.8 -1.8zM5.8 13.5h2.9a1.8 1.8 0 0 1 1.8 1.8v2.9a1.8 1.8 0 0 1 -1.8 1.8h-2.9a1.8 1.8 0 0 1 -1.8 -1.8v-2.9a1.8 1.8 0 0 1 1.8 -1.8zM15.3 13.5h2.9a1.8 1.8 0 0 1 1.8 1.8v2.9a1.8 1.8 0 0 1 -1.8 1.8h-2.9a1.8 1.8 0 0 1 -1.8 -1.8v-2.9a1.8 1.8 0 0 1 1.8 -1.8z")),
    /** ユーザー辞書 */
    BOOK(drawn("M12 6.5C10 5 7 4.5 4 5V18.5C7 18 10 18.5 12 20C14 18.5 17 18 20 18.5V5C17 4.5 14 5 12 6.5zM12 6.5V20")),
    /** テーマ */
    LOOK(drawn("M3 18L8 6L13 18M4.8 14H11.2M14.5 15a2.8 2.8 0 0 1 5.6 0a2.8 2.8 0 0 1 -5.6 0zM20.5 12V18")),
    CLOSE(icon { moveTo(6.5f, 6.5f); lineTo(17.5f, 17.5f); moveTo(17.5f, 6.5f); lineTo(6.5f, 17.5f) }),
    LEFT(icon { moveTo(14.5f, 6f); lineTo(8.5f, 12f); lineTo(14.5f, 18f) }),
    RIGHT(icon { moveTo(9.5f, 6f); lineTo(15.5f, 12f); lineTo(9.5f, 18f) }),
    UP(icon { moveTo(6f, 14.5f); lineTo(12f, 8.5f); lineTo(18f, 14.5f) }),
    MINUS(icon { moveTo(5.5f, 12f); horizontalLineTo(18.5f) }),
    PLUS(icon { moveTo(5.5f, 12f); horizontalLineTo(18.5f); moveTo(12f, 5.5f); verticalLineTo(18.5f) }),
    DOWN(icon { moveTo(6f, 9.5f); lineTo(12f, 15.5f); lineTo(18f, 9.5f) }),
}

@Composable
fun KeyIconImage(icon: KeyIcon, color: Color) = Icon(icon.image, contentDescription = null, Modifier.size(22.dp), tint = color)

private const val LINE = 1.5f

private fun drawn(path: String): ImageVector = drawn(24f, 24f, path to LINE)

private fun drawn(width: Float, height: Float, vararg lines: Pair<String, Float>): ImageVector =
    ImageVector.Builder(defaultWidth = width.dp, defaultHeight = height.dp, viewportWidth = width, viewportHeight = height)
        .apply {
            for ((path, line) in lines) addPath(
                addPathNodes(path), stroke = SolidColor(Color.Black), strokeLineWidth = line, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
            )
        }
        .build()

/** 「、。?!」。字のままだと書体ごとの余白で間隔がそろわないので、同じ太さと間隔の線で描く */
private val PUNCTUATION_MARKS = drawn(
    45.6f, 20f,
    "M3 12.2L6.2 15.8M14.5 13.7a2.1 2.1 0 0 1 4.2 0a2.1 2.1 0 0 1 -4.2 0zM27.4 6.9A3 3 0 1 1 32 9.5C30.8 10.3 30.4 10.9 30.4 11.9M42.6 4V11.9" to 1.35f,
    "M30.4 15.5h.01M42.6 15.5h.01" to 2.3f,
)
/** 「゛゜」。字の余白が大きく、「小」から離れて見えるので描く */
private val VOICE_MARKS = drawn(26f, 20f, "M4 6.4L6 9.6M8 5.2L10 8.4M15.6 7a1.9 1.9 0 0 1 3.8 0a1.9 1.9 0 0 1 -3.8 0z" to 1.35f)

@Composable
internal fun PunctuationMarks(color: Color) = Icon(PUNCTUATION_MARKS, contentDescription = null, Modifier.size(45.6.dp, 20.dp), tint = color)

@Composable
internal fun VoiceMarks(color: Color) = Icon(VOICE_MARKS, contentDescription = null, Modifier.size(26.dp, 20.dp), tint = color)

private fun icon(draw: PathBuilder.() -> Unit): ImageVector =
    ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = LINE,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathBuilder = draw,
        )
        .build()

private fun PathBuilder.circle(x: Float, y: Float, r: Float) {
    moveTo(x - r, y)
    arcToRelative(r, r, 0f, false, true, 2 * r, 0f)
    arcToRelative(r, r, 0f, false, true, -2 * r, 0f)
    close()
}

private fun PathBuilder.dot(x: Float, y: Float) {
    moveTo(x, y); lineTo(x + 0.01f, y)
}
