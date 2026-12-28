package app.kanae.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance

/** 明るさ。[BLACK] は、有機ELの画面で地が光らない黒 */
enum class Shade { AUTO, LIGHT, DARK, BLACK }

/** 色味のない配色。壁紙の色を使わないとき */
fun neutralColors(dark: Boolean): ColorScheme = if (dark) {
    darkColorScheme(
        primary = Color(0xFFE2E2E2), onPrimary = Color(0xFF1B1B1B),
        primaryContainer = Color(0xFF565656), onPrimaryContainer = Color(0xFFF5F5F5),
        secondaryContainer = Color(0xFF2B2B2B), onSecondaryContainer = Color(0xFFE6E6E6),
        surface = Color(0xFF3B3B3B), onSurface = Color(0xFFF2F2F2),
        surfaceVariant = Color(0xFF1B1B1B), onSurfaceVariant = Color(0xFFCFCFCF),
    )
} else {
    lightColorScheme(
        primary = Color(0xFF333333), onPrimary = Color.White,
        primaryContainer = Color(0xFFB8B8B8), onPrimaryContainer = Color(0xFF111111),
        secondaryContainer = Color(0xFFCDCDCD), onSecondaryContainer = Color(0xFF1B1B1B),
        surface = Color.White, onSurface = Color(0xFF1B1B1B),
        surfaceVariant = Color(0xFFE4E4E4), onSurfaceVariant = Color(0xFF444444),
    )
}

/** 地を真っ黒にし、キーだけを少し浮かせる */
fun ColorScheme.onBlack(): ColorScheme = copy(
    surface = Color(0xFF242424), onSurface = Color(0xFFF2F2F2), surfaceVariant = Color.Black, onSurfaceVariant = Color(0xFFCFCFCF),
)

/**
 * 選んでいる文節や候補の、背景と文字の色。
 *
 * 壁紙の色では primaryContainer がキーボードの地と同じ明るさになり、色味だけの違いでは見分けにくいので、濃くする。
 */
fun ColorScheme.chosen(): Pair<Color, Color> {
    val levels = listOf(primaryContainer.luminance() + 0.05f, surfaceVariant.luminance() + 0.05f)
    if (levels.max() / levels.min() >= 1.3f) return primaryContainer to onPrimaryContainer
    return lerp(primaryContainer, onSurface, 0.15f) to onSurface
}
