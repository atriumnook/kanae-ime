package app.kanae.ime

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kanae.bridge.LiveSettings
import app.kanae.ui.CandidateSize
import app.kanae.ui.Hand
import app.kanae.ui.KeyIcon
import app.kanae.ui.KeyIconImage
import app.kanae.ui.Shade
import app.kanae.ui.SplitMode
import app.kanae.ui.TypingSettings
import kotlin.math.abs

/** 設定画面で変えられるもの */
data class AppSettings(
    val typing: TypingSettings = TypingSettings(),
    val live: LiveSettings = LiveSettings(),
    /** 濁点や小さい字を省いた読みでも候補を出す */
    val omitMarks: Boolean = true,
    val zenz: Boolean = true,
    val clipHistory: Boolean = true,
    val clipHours: Int = 1,
)

/** 使い始める前に、端末の側で要る操作 */
enum class Readiness { DISABLED, NOT_CHOSEN, IN_USE }

/** 設定のほかに、画面へ出すもの */
class SettingsStatus(
    val readiness: Readiness = Readiness.IN_USE,
    val isKeyboardOpen: Boolean = false,
    val isTablet: Boolean = false,
    /** 開いたときにキーボードも出す。画面が低いと、設定が見えなくなる */
    val opensKeyboard: Boolean = true,
    val isZenzBroken: Boolean = false,
    val speed: KeyTimer.Summary? = null,
    val crashes: Int = 0,
)

class SettingsActions(
    /** 端末の設定か、入力方法の選択を開く */
    val getReady: () -> Unit = {},
    val openDictionary: () -> Unit = {},
    val openLayouts: () -> Unit = {},
    val clearLearning: () -> Unit = {},
    val readSpeed: () -> Unit = {},
    /** 入力の遅延のほかに、AI変換の時間、メモリ、電池も写す */
    val copySpeed: () -> Unit = {},
    /** 消して、ここから測り直す */
    val clearSpeed: () -> Unit = {},
    val copyCrashes: () -> Unit = {},
    val clearCrashes: () -> Unit = {},
)

private enum class Tab(val label: String, /** 下に入力欄を置き、打ちながら変えられる */ val hasField: Boolean) {
    KEYS("キー", true), CONVERSION("変換", true), LOOK("外観", true), DICTIONARY("辞書", false), OTHERS("その他", false)
}

/** 設定。タブは1階層で、キーボードに効くものは打ちながら変えられる。 */
@Composable
fun SettingsScreen(
    settings: AppSettings,
    change: (AppSettings) -> Unit,
    status: SettingsStatus,
    actions: SettingsActions,
    modifier: Modifier = Modifier,
    /** 増えるたびに、テーマのあるタブを開く */
    themeRequests: Int = 0,
) {
    var tab by rememberSaveable { mutableStateOf(if (themeRequests > 0) Tab.LOOK else Tab.KEYS) }
    var served by remember { mutableStateOf(themeRequests) }
    if (served != themeRequests) { served = themeRequests; tab = Tab.LOOK }
    // 画面を回しても保存しない。打った文を状態の保存先に残さないため
    var trial by remember { mutableStateOf("") }
    // 自分で閉じたあとは、タブを替えても開かない
    var isFolded by rememberSaveable { mutableStateOf(!status.opensKeyboard) }
    Column(modifier.fillMaxSize()) {
        Tabs(tab) { tab = it }
        // タブを替えたら、先頭から見せる
        key(tab) {
            Box(Modifier.weight(1f).fillMaxWidth(), Alignment.TopCenter) {
                Column(Modifier.widthIn(max = 720.dp).verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
                    if (status.readiness != Readiness.IN_USE) GetReady(status.readiness, actions.getReady)
                    val typing = settings.typing
                    fun changeTyping(next: TypingSettings) = change(settings.copy(typing = next))
                    when (tab) {
                        Tab.KEYS -> KeyItems(typing, ::changeTyping, status.isTablet)
                        Tab.CONVERSION -> ConversionItems(settings, change, status.isZenzBroken)
                        Tab.LOOK -> LookItems(typing, ::changeTyping)
                        Tab.DICTIONARY -> DictionaryItems(settings, change, actions)
                        Tab.OTHERS -> OtherItems(typing, ::changeTyping, status, actions)
                    }
                }
            }
        }
        if (tab.hasField && status.readiness == Readiness.IN_USE) TrialField(trial, { trial = it }, isFolded, { isFolded = it }, status.isKeyboardOpen)
    }
}

@Composable
private fun Tabs(chosen: Tab, choose: (Tab) -> Unit) = Column {
    Row(Modifier.fillMaxWidth().selectableGroup()) {
        for (tab in Tab.entries) {
            val color = if (tab == chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            Box(Modifier.weight(1f).height(48.dp).selectable(tab == chosen, role = Role.Tab) { choose(tab) }, Alignment.Center) {
                Text(tab.label, color = color, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                if (tab == chosen) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(2.dp).background(color))
            }
        }
    }
    Line()
}

@Composable
private fun Line() = Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))

@Composable
private fun GetReady(readiness: Readiness, onClick: () -> Unit) = Surface(
    Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp).clip(RoundedCornerShape(20.dp)).clickable(role = Role.Button, onClick = onClick),
    color = MaterialTheme.colorScheme.secondaryContainer,
) {
    Column(Modifier.fillMaxWidth().padding(16.dp, 12.dp)) {
        val isDisabled = readiness == Readiness.DISABLED
        Text(if (isDisabled) "Kanaeを有効にする" else "Kanaeに切り替える")
        Text(if (isDisabled) "端末の設定を開く" else "入力方法を選択", fontSize = 14.sp, lineHeight = 20.sp)
    }
}

/** 感度は、フリックとみなす距離を5段で選ぶ */
private val SENSITIVITY = listOf(28 to "低い", 22 to "やや低い", 16 to "標準", 12 to "やや高い", 8 to "高い")

@Composable
private fun KeyItems(typing: TypingSettings, change: (TypingSettings) -> Unit, isTablet: Boolean) {
    SectionTitle("キーボードの種類")
    // いま出ているほうの種類を変える
    val isDocked = isTablet && !typing.floating
    val kinds = if (isDocked) typing.tabletQwerty else typing.qwerty
    for ((isJapanese, name) in listOf(true to "日本語", false to "英字")) {
        LineChoiceRow(name, listOf(false to "12キー", true to "QWERTY"), kinds[isJapanese]) {
            val next = kinds.with(isJapanese, it)
            change(if (isDocked) typing.copy(tabletQwerty = next) else typing.copy(qwerty = next))
        }
    }
    if (isDocked) {
        if (!kinds.japanese || !kinds.latin) {
            ChoiceRow("12キーの配置", listOf(false to "机に置く", true to "両手で持つ"), typing.tabletHold) { change(typing.copy(tabletHold = it)) }
        }
        if (kinds.japanese || kinds.latin) ChoiceRow(
            "QWERTYの分割", listOf(SplitMode.LANDSCAPE to "横画面のみ", SplitMode.ALWAYS to "常に分割", SplitMode.NEVER to "オフ"), typing.split,
        ) { change(typing.copy(split = it)) }
    }
    if (isTablet) Note("フローティング中の種類は、別に保存されます。")
    SectionTitle("表示と操作")
    SwitchRow("フリックガイド", typing.flickGuide, "キーの上下左右に文字を表示") { change(typing.copy(flickGuide = it)) }
    SwitchRow("入力中もメニューを表示", typing.menuWhileTyping, "候補の左にツールのボタンを出す") { change(typing.copy(menuWhileTyping = it)) }
    StepRow("キーの高さ", typing.heightPercent, TypingSettings.HEIGHT_RANGE, 5, { "$it%" }) { change(typing.copy(heightPercent = it)) }
    StepRow("キーの角の丸み", typing.radiusDp, TypingSettings.RADIUS_RANGE, 3) { change(typing.copy(radiusDp = it)) }
    if (!isTablet) ChoiceRow("片手モード", listOf(Hand.BOTH to "オフ", Hand.LEFT to "左", Hand.RIGHT to "右"), typing.hand) { change(typing.copy(hand = it)) }
    StepRow(
        "フリック感度", SENSITIVITY.indices.minBy { abs(SENSITIVITY[it].first - typing.flickDp) }, SENSITIVITY.indices, show = { SENSITIVITY[it].second },
    ) { change(typing.copy(flickDp = SENSITIVITY[it].first)) }
    SwitchRow("フリックで濁点・小文字", typing.flickMarks, "フリックして戻すか、直角に曲げて入力") { change(typing.copy(flickMarks = it)) }
    SwitchRow("トグル入力", typing.multiTap, "同じキーを続けて押して文字を切り替える") { change(typing.copy(multiTap = it)) }
    SwitchRow("長押しで記号を入力", typing.holdSymbols, "QWERTYキーボードのみ") { change(typing.copy(holdSymbols = it)) }
    SwitchRow("振動", typing.haptics) { change(typing.copy(haptics = it)) }
    SwitchRow("キー操作音", typing.sound) { change(typing.copy(sound = it)) }
}

@Composable
private fun ConversionItems(settings: AppSettings, change: (AppSettings) -> Unit, isZenzBroken: Boolean) {
    val typing = settings.typing
    val live = settings.live
    ChoiceRow(
        "候補の文字サイズ", listOf(CandidateSize.SMALL to "小", CandidateSize.MEDIUM to "中", CandidateSize.LARGE to "大"), typing.candidateSize,
    ) { change(settings.copy(typing = typing.copy(candidateSize = it))) }
    SwitchRow("ライブ変換", live.enabled, "入力が止まると自動で変換") { change(settings.copy(live = live.copy(enabled = it))) }
    StepRow("変換までの時間", live.delayMs, 150..400, 50, { "$it ms" }) { change(settings.copy(live = live.copy(delayMs = it))) }
    StepRow("変換を始める文字数", live.minChars, 1..8, show = { "${it}文字" }) { change(settings.copy(live = live.copy(minChars = it))) }
    SwitchRow("濁点・小文字の省略", settings.omitMarks, "「かつこう」で「学校」も候補に表示") { change(settings.copy(omitMarks = it)) }
    SectionTitle("英字入力")
    SwitchRow("英単語の予測", typing.englishWords) { change(settings.copy(typing = typing.copy(englishWords = it))) }
    SwitchRow("自動大文字変換", typing.autoCapitalize, "文頭を大文字にする") { change(settings.copy(typing = typing.copy(autoCapitalize = it))) }
    SectionTitle("AI変換")
    SwitchRow(
        "AI変換(nagamochi)", settings.zenz, if (isZenzBroken) "nagamochiを読み込めませんでした" else "直前の文に合う候補を優先\n※省電力モード中は停止",
    ) { change(settings.copy(zenz = it)) }
}

@Composable
private fun LookItems(typing: TypingSettings, change: (TypingSettings) -> Unit) {
    ChoiceRow(
        "テーマ", listOf(Shade.AUTO to "端末の設定", Shade.LIGHT to "ライト", Shade.DARK to "ダーク", Shade.BLACK to "ブラック"), typing.shade,
    ) { change(typing.copy(shade = it)) }
    SwitchRow("壁紙の色を使う", typing.wallpaperColors) { change(typing.copy(wallpaperColors = it)) }
    StepRow("フローティング時の不透明度", typing.floatingPercent, TypingSettings.FLOATING_RANGE, 10, { "$it%" }) { change(typing.copy(floatingPercent = it)) }
}

@Composable
private fun DictionaryItems(settings: AppSettings, change: (AppSettings) -> Unit, actions: SettingsActions) {
    var asking by remember { mutableStateOf(false) }
    var isCleared by remember { mutableStateOf(false) }
    PlainRow("ユーザー辞書", "単語、定型文、固定した候補", actions.openDictionary)
    SwitchRow("クリップボード履歴", settings.clipHistory, "最大20件") { change(settings.copy(clipHistory = it)) }
    ChoiceRow("履歴の保存時間", CLIP_HOURS.map { it to "${it}時間" }, settings.clipHours) { change(settings.copy(clipHours = it)) }
    PlainRow("学習データを削除", if (isCleared) "削除しました" else null, { asking = true })
    if (asking) AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text("学習データを削除しますか？") },
        text = { Text("変換の学習内容と、絵文字などの使用履歴を削除します。この操作は取り消せません。") },
        confirmButton = { TextButton({ actions.clearLearning(); isCleared = true; asking = false }) { Text("削除") } },
        dismissButton = { TextButton({ asking = false }) { Text("キャンセル") } },
    )
}

/** コピーした文を覚えておく時間 */
val CLIP_HOURS = listOf(1, 6, 24)

@Composable
private fun OtherItems(typing: TypingSettings, change: (TypingSettings) -> Unit, status: SettingsStatus, actions: SettingsActions) {
    PlainRow("配列とローマ字", typing.letters.name, actions.openLayouts)
    SwitchRow("Shift+Spaceで言語を切り替え", typing.shiftSpace, "外付けキーボードのみ") { change(typing.copy(shiftSpace = it)) }
    SectionTitle("入力テスト")
    var text by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    val field = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp)
    OutlinedTextField(text, { text = it }, field, label = { Text("テキスト") })
    OutlinedTextField(
        password, { password = it }, field, label = { Text("パスワード") }, singleLine = true,
        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
    )
    SectionTitle("診断")
    val speed = status.speed
    PlainRow("入力の遅延", if (speed == null) "計測データなし" else "中央値 ${speed.median} ms、95% ${speed.slow} ms(直近${speed.count}回)") {
        TextButton(actions.readSpeed) { Text("更新") }
    }
    PlainRow("計測結果", "入力内容は含まれません") {
        TextButton(actions.copySpeed) { Text("コピー") }
        TextButton(actions.clearSpeed) { Text("リセット") }
    }
    PlainRow("クラッシュログ", "${status.crashes}件(入力内容は含まれません)") {
        if (status.crashes > 0) {
            TextButton(actions.copyCrashes) { Text("コピー") }
            TextButton(actions.clearCrashes) { Text("削除") }
        }
    }
}

/** 画面の下に置く入力欄。ここへ打ちながら、上の設定を変える */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun TrialField(text: String, change: (String) -> Unit, isFolded: Boolean, fold: (Boolean) -> Unit, isOpen: Boolean) {
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    fun open() { focus.requestFocus(); keyboard?.show() }
    LaunchedEffect(Unit) { if (!isFolded) open() }
    Line()
    Row(Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(text, change, Modifier.weight(1f).focusRequester(focus), placeholder = { Text("入力テスト") }, maxLines = 2)
        IconButton(
            { fold(isOpen); if (isOpen) { keyboard?.hide(); focusManager.clearFocus() } else open() },
            Modifier.semantics { contentDescription = if (isOpen) "キーボードを閉じる" else "キーボードを開く" },
        ) { KeyIconImage(if (isOpen) KeyIcon.DOWN else KeyIcon.UP, LocalContentColor.current) }
    }
}
