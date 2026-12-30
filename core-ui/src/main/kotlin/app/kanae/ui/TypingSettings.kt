package app.kanae.ui

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.dp

/** 片手で使うときに、キーボードを寄せる側。[BOTH] は寄せない。スマートフォンだけに効く */
enum class Hand { BOTH, LEFT, RIGHT }

/** 候補バーに並べる候補の大きさ。小さいほど、多く並ぶ */
enum class CandidateSize(internal val sp: Int, internal val paddingDp: Int, internal val minWidthDp: Int) {
    SMALL(14, 6, 40), MEDIUM(15, 8, 44), LARGE(17, 12, 44)
}

/** 打鍵の好み。設定画面で変え、開いているキーボードにもすぐ効く。 */
data class TypingSettings(
    /** スマートフォンと、浮かせているときのキーボードの種類 */
    val qwerty: QwertyChoice = QwertyChoice(),
    /** タブレットで、下に固定しているときの種類 */
    val tabletQwerty: QwertyChoice = QwertyChoice(japanese = true, latin = true),
    val split: SplitMode = SplitMode.LANDSCAPE,
    val haptics: Boolean = true,
    val sound: Boolean = false,
    /** 標準の高さに対する割合 */
    val heightPercent: Int = 100,
    /** この距離だけ動いたらフリックとみなす。小さいほど軽い */
    val flickDp: Int = 16,
    val hand: Hand = Hand.BOTH,
    val autoCapitalize: Boolean = true,
    /** 外付けキーボードの Shift+空白で、日本語と英字を切り替える */
    val shiftSpace: Boolean = false,
    val floating: Boolean = false,
    /** QWERTY のキーを押し続けると、右上の記号を入れる */
    val holdSymbols: Boolean = true,
    /** 12キーで、同じキーを続けて押すと「あ、い、う」と替わる */
    val multiTap: Boolean = false,
    /** 英字を打っている間に、続きの予測と綴りの訂正を出す */
    val englishWords: Boolean = true,
    /** 画面の QWERTY の並び */
    val letters: LetterLayout = LetterLayout.QWERTY,
    /** 外付けキーボードの並び */
    val hardLetters: LetterLayout = LetterLayout.QWERTY,
    val shade: Shade = Shade.AUTO,
    /** 壁紙の色に合わせる。切ると色味のない配色 */
    val wallpaperColors: Boolean = true,
    /** キーの角の丸み */
    val radiusDp: Int = 9,
    /** 浮かせたキーボードの濃さ。下のアプリを透かして見る */
    val floatingPercent: Int = 100,
    val candidateSize: CandidateSize = CandidateSize.SMALL,
    /** 12キーの四辺に、払うと入る字を小さく出す */
    val flickGuide: Boolean = false,
    /** 12キーで、払って戻すか直角に曲げると、濁点か小文字にする */
    val flickMarks: Boolean = true,
    /** タブレットの12キーを、両手で持って打つ配置にする。切ると、机に置いて打つ配置 */
    val tabletHold: Boolean = false,
    /** 打っている間も、左端にツールのボタンを出す */
    val menuWhileTyping: Boolean = true,
    /** ツールバーに置くもの */
    val tools: List<Tool> = Tool.PHONE,
    val tabletTools: List<Tool> = Tool.TABLET,
) {
    /** タブレットでは、浮かせていても同じ並びを使う */
    fun toolsFor(state: KeyboardUiState) = if (state.canFloat) tabletTools else tools
    fun withTools(isTablet: Boolean, next: List<Tool>) = if (isTablet) copy(tabletTools = next) else copy(tools = next)

    companion object {
        val HEIGHT_RANGE = 80..130
        val FLICK_RANGE = 8..28
        val RADIUS_RANGE = 0..24
        val FLOATING_RANGE = 40..100
    }
}

enum class KeySound { STANDARD, SPACE, DELETE, ENTER }

/** 押した手応え。出すかどうかの設定も、受け手が見る。 */
interface KeyFeedback {
    fun press(sound: KeySound)
    /** 滑らせて1つ動いた */
    fun step()

    object None : KeyFeedback {
        override fun press(sound: KeySound) = Unit
        override fun step() = Unit
    }
}

internal val LocalKeyFeedback = staticCompositionLocalOf<KeyFeedback> { KeyFeedback.None }
/** キーの見た目と、触れる範囲の端とのすき間 */
internal val LocalKeyGap = compositionLocalOf { 2.5.dp } // 試験なし: 見た目だけの値
internal val LocalTyping = compositionLocalOf { TypingSettings() }
