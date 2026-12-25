package app.kanae.ime.android

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PlatformImeOptions
import app.kanae.bridge.UserWord
import app.kanae.ime.DictionaryScreen
import app.kanae.ime.Entry
import app.kanae.ime.FieldPolicy
import app.kanae.ime.R
import app.kanae.ime.UserDataFile
import java.io.IOException

/** 単語と定型文の編集。書き出しと読み込みは、システムのファイル選択を通すので権限が要らない。 */
class DictionaryActivity : ComponentActivity() {
    private val store by lazy { SharedEngine.userStore(this) }
    private val preferences by lazy { KeyboardPreferences(this) }
    private var message by mutableStateOf<String?>(null)
    /** キーボードから、選んだ語を登録するために開かれた */
    private var requested by mutableStateOf<Entry?>(null)

    private val export = registerForActivityResult(CreateDocument("text/tab-separated-values")) { it?.let(::write) }
    private val import = registerForActivityResult(OpenDocument()) { it?.let(::read) }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        requested = intent.word()
        setContent {
            KanaeTheme {
                Surface(Modifier.fillMaxSize()) {
                    key(requested) {
                        DictionaryScreen(
                            store.data, { store.data = it; message = null },
                            onExport = { export.launch("kanae.tsv") },
                            onImport = { import.launch(arrayOf("*/*")) },
                            message, Modifier.safeDrawingPadding(), requested,
                            readingOptions = KeyboardOptions(platformImeOptions = PlatformImeOptions(FieldPolicy.READING)),
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        requested = intent.word()
    }

    private fun write(uri: Uri) = report {
        val text = UserDataFile(store.data, preferences.exported).encode()
        // 「wt」は、前に書き出したファイルを選んだとき、古い内容の残りを消すため
        (contentResolver.openOutputStream(uri, "wt") ?: throw IOException()).use { it.write(text.toByteArray()) }
        getString(R.string.exported, store.data.words.size, store.data.phrases.size)
    }

    private fun read(uri: Uri) = report {
        val bytes = (contentResolver.openInputStream(uri) ?: throw IOException()).use { it.readBytes() }
        val file = UserDataFile.parse(UserDataFile.decode(bytes))
        val before = store.data
        store.data = before + file.data
        preferences.import(file.settings)
        SharedEngine.get(this).setLive(preferences.live)
        val added = store.data.size - before.size
        getString(R.string.imported, added, file.data.size - added, file.skippedLines)
    }

    private fun report(work: () -> String) {
        message = try { work() } catch (_: IOException) { getString(R.string.file_failed) }
    }

    companion object {
        private const val SURFACE = "surface"
        private const val READING = "reading"

        /** [surface] を登録する画面を開く。空なら一覧だけ */
        fun intent(context: Context, surface: String = "", reading: String = "") =
            Intent(context, DictionaryActivity::class.java).putExtra(SURFACE, surface).putExtra(READING, reading)

        private fun Intent.word() = getStringExtra(SURFACE)?.ifEmpty { null }
            ?.let { Entry.Word(UserWord(getStringExtra(READING).orEmpty(), it)) }
    }
}
