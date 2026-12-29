package app.kanae.ime.android

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import app.kanae.ime.R
import app.kanae.ui.Shade
import app.kanae.ui.TypingSettings
import app.kanae.ui.kanaeTypography
import app.kanae.ui.neutralColors
import app.kanae.ui.onBlack

/** フォントにない文字は端末のフォントで補われる。キーの字はどれも、このフォントにあるものだけを使う。 */
private val typography = kanaeTypography(
    FontFamily(
        Font(R.font.ibm_plex_sans_jp_regular, FontWeight.Normal),
        Font(R.font.ibm_plex_sans_jp_medium, FontWeight.Medium),
    ),
)

/** 初めは壁紙の色(Material You)と端末の明るさに合わせる。minSdk 31 なので壁紙の色は必ず使える。 */
@Composable
internal fun KanaeTheme(look: TypingSettings = TypingSettings(), content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = when (look.shade) {
        Shade.AUTO -> isSystemInDarkTheme()
        Shade.LIGHT -> false
        Shade.DARK, Shade.BLACK -> true
    }
    val colors = when {
        !look.wallpaperColors -> neutralColors(dark)
        dark -> dynamicDarkColorScheme(context)
        else -> dynamicLightColorScheme(context)
    }
    MaterialTheme(if (look.shade == Shade.BLACK) colors.onBlack() else colors, typography = typography, content = content)
}
