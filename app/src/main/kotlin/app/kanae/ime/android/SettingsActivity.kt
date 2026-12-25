package app.kanae.ime.android

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.kanae.bridge.LiveSettings
import app.kanae.ime.R
import app.kanae.ime.ZenzExample
import app.kanae.ime.ZenzResult
import app.kanae.ime.ZenzTrial
import app.kanae.ime.msWithin
import app.kanae.ui.Hand
import app.kanae.ui.Shade
import app.kanae.ui.TypingSettings
import kotlin.math.roundToInt

/** 有効化と切り替えの案内、試し打ちの欄、打鍵・自動変換・学習の設定。 */
class SettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val preferences = KeyboardPreferences(this)
        setContent {
            KanaeTheme {
                Surface(Modifier.fillMaxSize()) {
                    SetupScreen(
                        openSettings = { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) },
                        showPicker = { getSystemService(InputMethodManager::class.java)?.showInputMethodPicker() },
                    ) {
                        TypingSection(preferences.typing) { preferences.typing = it }
                        LookSection(preferences.typing) { preferences.typing = it }
                        LayoutSection(
                            openLayouts = { startActivity(Intent(this@SettingsActivity, LayoutActivity::class.java)) },
                            openApps = { startActivity(Intent(this@SettingsActivity, AppsActivity::class.java)) },
                        )
                        HardwareSection(preferences.typing) { preferences.typing = it }
                        LiveSettingsSection(preferences.live) {
                            preferences.live = it
                            // 試し打ちの欄で、すぐ違いがわかるようにする
                            SharedEngine.get(this@SettingsActivity).setLive(it)
                        }
                        if (SharedZenz.isIncluded(this@SettingsActivity)) ZenzSection(preferences)
                        DataSection(
                            preferences,
                            openDictionary = { startActivity(DictionaryActivity.intent(this@SettingsActivity)) },
                        )
                        LearningSection {
                            SharedEngine.get(this@SettingsActivity).clearLearning()
                            preferences.recentSymbols = emptyList()
                        }
                        SpeedSection()
                        TroubleSection(
                            read = { Troubles.read(this@SettingsActivity) },
                            copy = { text ->
                                getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(getString(R.string.trouble_title), text))
                            },
                            clear = { Troubles.clear(this@SettingsActivity) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SetupScreen(openSettings: () -> Unit, showPicker: () -> Unit, settings: @Composable () -> Unit) {
    var text by remember { mutableStateOf("") }
    // 画面回転でも保存しない。パスワード欄の値を状態の保存先に残さないため
    var password by remember { mutableStateOf("") }
    Column(
        Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium)
        Text(stringResource(R.string.privacy_note))
        Button(openSettings, Modifier.fillMaxWidth()) { Text(stringResource(R.string.step_enable, stringResource(R.string.app_name))) }
        Button(showPicker, Modifier.fillMaxWidth()) { Text(stringResource(R.string.step_switch, stringResource(R.string.app_name))) }
        OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.try_text)) })
        OutlinedTextField(
            password, { password = it }, Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.try_password)) },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        )
        settings()
    }
}

@Composable
private fun TypingSection(typing: TypingSettings, change: (TypingSettings) -> Unit) {
    Text(stringResource(R.string.typing_title), style = MaterialTheme.typography.titleLarge)
    SwitchRow(R.string.typing_haptics, typing.haptics) { change(typing.copy(haptics = it)) }
    SwitchRow(R.string.typing_sound, typing.sound) { change(typing.copy(sound = it)) }
    SwitchRow(R.string.typing_capitalize, typing.autoCapitalize) { change(typing.copy(autoCapitalize = it)) }
    SwitchRow(R.string.typing_words, typing.englishWords) { change(typing.copy(englishWords = it)) }
    SwitchRow(R.string.typing_hold, typing.holdSymbols) { change(typing.copy(holdSymbols = it)) }
    SwitchRow(R.string.typing_multi_tap, typing.multiTap) { change(typing.copy(multiTap = it)) }
    Text(stringResource(R.string.typing_height, typing.heightPercent))
    Steps(typing.heightPercent, TypingSettings.HEIGHT_RANGE, 5) { change(typing.copy(heightPercent = it)) }
    Text(stringResource(R.string.typing_flick, typing.flickDp))
    Steps(typing.flickDp, TypingSettings.FLICK_RANGE, 2) { change(typing.copy(flickDp = it)) }
    Text(stringResource(R.string.typing_hand))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((hand, label) in listOf(Hand.LEFT to R.string.hand_left, Hand.BOTH to R.string.hand_both, Hand.RIGHT to R.string.hand_right)) {
            FilterChip(typing.hand == hand, { change(typing.copy(hand = hand)) }, { Text(stringResource(label)) })
        }
    }
}

@Composable
private fun LookSection(typing: TypingSettings, change: (TypingSettings) -> Unit) {
    Text(stringResource(R.string.look_title), style = MaterialTheme.typography.titleLarge)
    Text(stringResource(R.string.look_shade))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val labels = listOf(
            Shade.AUTO to R.string.shade_auto, Shade.LIGHT to R.string.shade_light,
            Shade.DARK to R.string.shade_dark, Shade.BLACK to R.string.shade_black,
        )
        for ((shade, label) in labels) FilterChip(typing.shade == shade, { change(typing.copy(shade = shade)) }, { Text(stringResource(label)) })
    }
    SwitchRow(R.string.look_wallpaper, typing.wallpaperColors) { change(typing.copy(wallpaperColors = it)) }
    Text(stringResource(R.string.look_radius, typing.radiusDp))
    Steps(typing.radiusDp, TypingSettings.RADIUS_RANGE, 3) { change(typing.copy(radiusDp = it)) }
    Text(stringResource(R.string.look_floating, typing.floatingPercent))
    Steps(typing.floatingPercent, TypingSettings.FLOATING_RANGE, 10) { change(typing.copy(floatingPercent = it)) }
}

@Composable
private fun TroubleSection(read: () -> List<String>, copy: (String) -> Unit, clear: () -> Unit) {
    var records by remember { mutableStateOf(read()) }
    Text(stringResource(R.string.trouble_title), style = MaterialTheme.typography.titleLarge)
    Text(stringResource(R.string.trouble_note))
    if (records.isEmpty()) return Text(stringResource(R.string.trouble_none))
    Text(stringResource(R.string.trouble_count, records.size))
    OutlinedButton({ copy(records.joinToString("\n\n")) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.trouble_copy)) }
    OutlinedButton({ clear(); records = read() }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.trouble_clear)) }
}

@Composable
private fun LayoutSection(openLayouts: () -> Unit, openApps: () -> Unit) {
    Text(stringResource(R.string.layout_title), style = MaterialTheme.typography.titleLarge)
    Text(stringResource(R.string.layout_note))
    OutlinedButton(openLayouts, Modifier.fillMaxWidth()) { Text(stringResource(R.string.layout_open)) }
    Text(stringResource(R.string.apps_note))
    OutlinedButton(openApps, Modifier.fillMaxWidth()) { Text(stringResource(R.string.apps_open)) }
}

@Composable
private fun HardwareSection(typing: TypingSettings, change: (TypingSettings) -> Unit) {
    Text(stringResource(R.string.hardware_title), style = MaterialTheme.typography.titleLarge)
    Text(stringResource(R.string.hardware_note))
    SwitchRow(R.string.hardware_shift_space, typing.shiftSpace) { change(typing.copy(shiftSpace = it)) }
}

@Composable
private fun SwitchRow(@StringRes label: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(label), Modifier.weight(1f))
        Switch(checked, onChange)
    }
}

/** [step] きざみのスライダー */
@Composable
private fun Steps(value: Int, range: IntRange, step: Int, onChange: (Int) -> Unit) = Slider(
    value.toFloat(), { onChange((it / step).roundToInt() * step) },
    valueRange = range.first.toFloat()..range.last.toFloat(), steps = (range.last - range.first) / step - 1,
)

@Composable
private fun LiveSettingsSection(initial: LiveSettings, onChange: (LiveSettings) -> Unit) {
    var live by remember { mutableStateOf(initial) }
    fun change(next: LiveSettings) { live = next; onChange(next) }
    Text(stringResource(R.string.live_title), style = MaterialTheme.typography.titleLarge)
    SwitchRow(R.string.live_enabled, live.enabled) { change(live.copy(enabled = it)) }
    Text(stringResource(R.string.live_delay, live.delayMs))
    Slider(
        live.delayMs.toFloat(), { change(live.copy(delayMs = it.roundToInt() / 50 * 50)) },
        enabled = live.enabled, valueRange = 150f..400f, steps = 4,
    )
    Text(stringResource(R.string.live_min_chars, live.minChars))
    Slider(
        live.minChars.toFloat(), { change(live.copy(minChars = it.roundToInt())) },
        enabled = live.enabled, valueRange = 1f..8f, steps = 6,
    )
}

@Composable
private fun ZenzSection(preferences: KeyboardPreferences) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    var enabled by remember { mutableStateOf(preferences.zenz) }
    var trying by remember { mutableStateOf<Int?>(null) }
    var results by remember { mutableStateOf(emptyList<ZenzResult>()) }
    var failed by remember { mutableStateOf(false) }
    val examples = remember { context.assets.open("zenz_examples.tsv").bufferedReader().use { ZenzExample.parse(it.readText()) } }
    val trial = remember { ZenzTrial(SharedEngine.get(context)) }

    fun tryFrom(index: Int, done: List<ZenzResult>) {
        trying = index.takeIf { it < examples.size }
        val example = examples.getOrNull(index)
        if (example == null) {
            results = done
            return
        }
        val (before, draft) = trial.convert(example)
        if (draft == null) return tryFrom(index + 1, done + ZenzResult(example.context, before, before, 0))
        SharedZenz.run(context, {
            val start = SystemClock.elapsedRealtime()
            it.refine(draft, example.context, TRY_LIMIT_MS).joinToString("") to SystemClock.elapsedRealtime() - start
        }) { answer ->
            if (answer == null) { trying = null; failed = true } else {
                tryFrom(index + 1, done + ZenzResult(example.context, before, answer.first, answer.second))
            }
        }
    }

    Text(stringResource(R.string.zenz_title), style = MaterialTheme.typography.titleLarge)
    Text(stringResource(R.string.zenz_note))
    SwitchRow(R.string.zenz_enabled, enabled) { enabled = it; preferences.zenz = it }
    Text(stringResource(R.string.zenz_try_note))
    // 変換エンジンはキーボードと共有しているので、打ちかけの文字を先に確定させる
    OutlinedButton({ focus.clearFocus(); failed = false; tryFrom(0, emptyList()) }, Modifier.fillMaxWidth(), enabled = trying == null) {
        Text(stringResource(R.string.zenz_try))
    }
    trying?.let { Text(stringResource(R.string.zenz_trying, it + 1, examples.size)) }
    if (failed) Text(stringResource(R.string.zenz_failed))
    if (results.isEmpty() || trying != null) return
    Text(stringResource(R.string.zenz_result, results.size, results.count { it.before != it.after }, results.msWithin(50), results.msWithin(95)))
    for (r in results) {
        Text(if (r.before == r.after) stringResource(R.string.zenz_same, r.context, r.after) else stringResource(R.string.zenz_changed, r.context, r.before, r.after))
    }
}

/** 速さを測るときは、途中でやめさせない */
private const val TRY_LIMIT_MS = 10_000

@Composable
private fun DataSection(preferences: KeyboardPreferences, openDictionary: () -> Unit) {
    var clips by remember { mutableStateOf(preferences.clipHistory) }
    Text(stringResource(R.string.data_title), style = MaterialTheme.typography.titleLarge)
    Text(stringResource(R.string.data_note))
    OutlinedButton(openDictionary, Modifier.fillMaxWidth()) { Text(stringResource(R.string.data_open)) }
    SwitchRow(R.string.clip_history, clips) { clips = it; preferences.clipHistory = it }
}

/** 打っている間は動かさない。押したときだけ読む */
@Composable
private fun SpeedSection() {
    var speed by remember { mutableStateOf(KanaeInputMethodService.keyTimer.summary()) }
    Text(stringResource(R.string.speed_title), style = MaterialTheme.typography.titleLarge)
    Text(speed?.let { stringResource(R.string.speed_result, it.count, it.median, it.slow) } ?: stringResource(R.string.speed_none))
    OutlinedButton({ speed = KanaeInputMethodService.keyTimer.summary() }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.speed_read)) }
}

@Composable
private fun LearningSection(clear: () -> Unit) {
    var asking by remember { mutableStateOf(false) }
    var cleared by remember { mutableStateOf(false) }
    Text(stringResource(R.string.learning_title), style = MaterialTheme.typography.titleLarge)
    Text(stringResource(R.string.learning_note))
    OutlinedButton({ asking = true }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.learning_clear)) }
    if (cleared) Text(stringResource(R.string.learning_cleared))
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            text = { Text(stringResource(R.string.learning_confirm)) },
            confirmButton = {
                TextButton({ clear(); cleared = true; asking = false }) { Text(stringResource(R.string.learning_clear_yes)) }
            },
            dismissButton = { TextButton({ asking = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
