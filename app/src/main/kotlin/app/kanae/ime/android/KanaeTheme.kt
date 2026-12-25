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
import app.kanae.ui.kanaeTypography

/** フォントにない文字は端末のフォントで補われる。キーの字はどれも、このフォントにあるものだけを使う。 */
private val typography = kanaeTypography(
    FontFamily(
        Font(R.font.ibm_plex_sans_jp_regular, FontWeight.Normal),
        Font(R.font.ibm_plex_sans_jp_medium, FontWeight.Medium),
    ),
)

/** 壁紙の色(Material You)に合わせる。minSdk 31 なので必ず使える。 */
@Composable
internal fun KanaeTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context),
        typography = typography,
        content = content,
    )
}
