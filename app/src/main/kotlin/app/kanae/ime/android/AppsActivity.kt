package app.kanae.ime.android

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import app.kanae.ime.AppName
import app.kanae.ime.AppsScreen
import java.text.Collator
import java.util.Locale
import kotlin.concurrent.thread

/** アプリごとに、入力を始める言語を決める画面。 */
class AppsActivity : ComponentActivity() {
    private var apps by mutableStateOf<List<AppName>?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val preferences = KeyboardPreferences(this)
        var languages by mutableStateOf(preferences.appLanguages)
        setContent {
            KanaeTheme {
                Surface(Modifier.fillMaxSize()) {
                    AppsScreen(apps, languages, { languages = it; preferences.appLanguages = it }, Modifier.safeDrawingPadding())
                }
            }
        }
        // 名前はアプリを1つずつ開いて読むので、画面を待たせない
        thread(name = "apps") {
            val found = launchable()
            runOnUiThread { apps = found }
        }
    }

    /** ホーム画面に並ぶアプリ */
    private fun launchable(): List<AppName> {
        val collator = Collator.getInstance(Locale.getDefault())
        return packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { AppName(it.activityInfo.packageName, it.loadLabel(packageManager).toString()) }
            .distinctBy { it.id }
            .sortedWith(compareBy(collator) { it.label })
    }
}
