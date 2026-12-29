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
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * 記号のキーの絵。文字で書くと書体にない字が端末のフォントで補われ、
 * 色つきの絵文字になったり端末ごとに形が変わったりするので、単色の線で描く。
 */
enum class KeyIcon(internal val image: ImageVector) {
    GLOBE(
        icon {
            circle(12f, 12f, 8.5f)
            moveTo(3.5f, 12f); horizontalLineTo(20.5f)
            moveTo(12f, 3.5f); curveTo(7f, 8.5f, 7f, 15.5f, 12f, 20.5f)
            moveTo(12f, 3.5f); curveTo(17f, 8.5f, 17f, 15.5f, 12f, 20.5f)
        },
    ),
    BACKSPACE(
        icon {
            moveTo(8.5f, 5.5f); horizontalLineTo(21f); verticalLineTo(18.5f); horizontalLineTo(8.5f); lineTo(3f, 12f); close()
            moveTo(11.5f, 9.2f); lineTo(17.1f, 14.8f)
            moveTo(17.1f, 9.2f); lineTo(11.5f, 14.8f)
        },
    ),
    ENTER(
        icon {
            moveTo(19.5f, 6f); verticalLineTo(13.5f); horizontalLineTo(5f)
            moveTo(9f, 9.5f); lineTo(5f, 13.5f); lineTo(9f, 17.5f)
        },
    ),
    SHIFT(
        icon {
            moveTo(12f, 4f); lineTo(4.5f, 12f); horizontalLineTo(8.5f); verticalLineTo(19f)
            horizontalLineTo(15.5f); verticalLineTo(12f); horizontalLineTo(19.5f); close()
        },
    ),

    /** QWERTY へ */
    QWERTY(
        icon {
            moveTo(2.5f, 6f); horizontalLineTo(21.5f); verticalLineTo(18f); horizontalLineTo(2.5f); close()
            for (x in listOf(6f, 10f, 14f, 18f)) dot(x, 9.5f)
            for (x in listOf(6f, 18f)) dot(x, 14.5f)
            moveTo(9.5f, 14.5f); horizontalLineTo(14.5f)
        },
    ),

    /** 左右に分けた QWERTY */
    SPLIT(
        icon {
            for (x in listOf(2.5f, 14.5f)) { moveTo(x, 6f); horizontalLineTo(x + 7f); verticalLineTo(18f); horizontalLineTo(x); close() }
        },
    ),

    /** 12キーへ */
    TWELVE_KEYS(
        icon {
            for (y in listOf(4.5f, 9.5f, 14.5f, 19.5f)) for (x in listOf(6f, 12f, 18f)) circle(x, y, 0.9f)
        },
    ),
    SHIFT_LOCK(
        icon {
            moveTo(12f, 2.5f); lineTo(4.5f, 10.5f); horizontalLineTo(8.5f); verticalLineTo(16f)
            horizontalLineTo(15.5f); verticalLineTo(10.5f); horizontalLineTo(19.5f); close()
            moveTo(7f, 20.5f); horizontalLineTo(17f)
        },
    ),
    /** 浮かせる */
    FLOAT(
        icon {
            moveTo(3f, 9f); verticalLineTo(4f); horizontalLineTo(21f); verticalLineTo(20f); horizontalLineTo(16f)
            moveTo(3f, 12f); horizontalLineTo(13f); verticalLineTo(20f); horizontalLineTo(3f); close()
        },
    ),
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
    SETTINGS(
        icon {
            for ((y, x) in listOf(6f to 15f, 12f to 8.5f, 18f to 13f)) {
                moveTo(3.5f, y); horizontalLineTo(x - 2f)
                circle(x, y, 2f)
                moveTo(x + 2f, y); horizontalLineTo(20.5f)
            }
        },
    ),

    /** 右に寄せたキーボード */
    ONE_HAND(
        icon {
            moveTo(2.5f, 6f); horizontalLineTo(21.5f); verticalLineTo(18f); horizontalLineTo(2.5f); close()
            moveTo(9f, 6f); verticalLineTo(18f)
            for (y in listOf(10f, 14f)) for (x in listOf(13f, 17.5f)) dot(x, y)
        },
    ),
    /** 両手の幅へ広げる */
    EXPAND(
        icon {
            moveTo(3f, 12f); horizontalLineTo(21f)
            moveTo(7f, 8f); lineTo(3f, 12f); lineTo(7f, 16f)
            moveTo(17f, 8f); lineTo(21f, 12f); lineTo(17f, 16f)
        },
    ),
    UNDO(
        icon {
            moveTo(8.5f, 5f); lineTo(4f, 9.5f); lineTo(8.5f, 14f)
            moveTo(4f, 9.5f); horizontalLineTo(14.5f); arcToRelative(4.75f, 4.75f, 0f, false, true, 0f, 9.5f); horizontalLineTo(9f)
        },
    ),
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
    CLIP(
        icon {
            moveTo(8.5f, 5f); horizontalLineTo(5f); verticalLineTo(20.5f); horizontalLineTo(19f); verticalLineTo(5f); horizontalLineTo(15.5f)
            moveTo(8.5f, 3f); horizontalLineTo(15.5f); verticalLineTo(7f); horizontalLineTo(8.5f); close()
            moveTo(8.5f, 11.5f); horizontalLineTo(15.5f)
            moveTo(8.5f, 15.5f); horizontalLineTo(13f)
        },
    ),
    /** 残しておく */
    PIN(
        icon {
            moveTo(8f, 3.5f); horizontalLineTo(16f)
            moveTo(9.5f, 3.5f); verticalLineTo(10f); lineTo(6.5f, 14f); horizontalLineTo(17.5f); lineTo(14.5f, 10f); verticalLineTo(3.5f)
            moveTo(12f, 14f); verticalLineTo(20.5f)
        },
    ),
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

private fun icon(draw: PathBuilder.() -> Unit): ImageVector =
    ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.7f,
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
