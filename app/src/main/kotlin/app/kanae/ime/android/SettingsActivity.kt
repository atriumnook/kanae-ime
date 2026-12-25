package app.kanae.ime.android

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.kanae.bridge.LiveSettings
import app.kanae.ime.R
import kotlin.math.roundToInt

/** 有効化と切り替えの案内、試し打ちの欄、自動変換と学習の設定。 */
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
                        LiveSettingsSection(preferences.live) {
                            preferences.live = it
                            // 試し打ちの欄で、すぐ違いがわかるようにする
                            SharedEngine.get(this@SettingsActivity).setLive(it)
                        }
                        LearningSection { SharedEngine.get(this@SettingsActivity).clearLearning() }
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
        Button(openSettings, Modifier.fillMaxWidth()) { Text(stringResource(R.string.step_enable)) }
        Button(showPicker, Modifier.fillMaxWidth()) { Text(stringResource(R.string.step_switch)) }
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
private fun LiveSettingsSection(initial: LiveSettings, onChange: (LiveSettings) -> Unit) {
    var live by remember { mutableStateOf(initial) }
    fun change(next: LiveSettings) { live = next; onChange(next) }
    Text(stringResource(R.string.live_title), style = MaterialTheme.typography.titleLarge)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.live_enabled), Modifier.weight(1f))
        Switch(live.enabled, { change(live.copy(enabled = it)) })
    }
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
