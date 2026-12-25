package app.kanae.ime.android

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import app.kanae.bridge.BadTableException
import app.kanae.bridge.LetterTable
import app.kanae.bridge.RomajiRule
import app.kanae.bridge.Tables
import app.kanae.ime.LayoutScreen
import app.kanae.ime.R
import app.kanae.ime.TableActions
import app.kanae.ime.UserDataFile
import app.kanae.ui.LetterLayout
import java.io.IOException

/** 英字の並びとローマ字の規則。ファイルはシステムの選択画面を通すので、権限が要らない。 */
class LayoutActivity : ComponentActivity() {
    private val preferences by lazy { KeyboardPreferences(this) }
    private var custom by mutableStateOf<LetterLayout?>(null)
    private var rules by mutableStateOf(emptyList<RomajiRule>())
    private var message by mutableStateOf<String?>(null)

    private val importLetters = registerForActivityResult(OpenDocument()) { uri -> uri?.let { report { readLetters(it) } } }
    private val importRomaji = registerForActivityResult(OpenDocument()) { uri -> uri?.let { report { readRomaji(it) } } }
    private val exportLetters = registerForActivityResult(CreateDocument("application/json")) { uri ->
        uri?.let { report { write(it, preferences.typing.letters.run { Tables.lettersJson(LetterTable(name, rows)) }) } }
    }
    private val exportRomaji = registerForActivityResult(CreateDocument("application/json")) { uri ->
        uri?.let { report { write(it, Tables.romajiJson(rules)) } }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        custom = preferences.customLetters
        rules = preferences.romaji
        setContent {
            KanaeTheme {
                Surface(Modifier.fillMaxSize()) {
                    LayoutScreen(
                        preferences.typing, { preferences.typing = it }, custom,
                        TableActions(
                            import = { importLetters.launch(ANY) },
                            export = { exportLetters.launch("kanae-layout.json") },
                            remove = if (custom == null) null else ({ useLetters(null); message = null }),
                        ),
                        rules,
                        TableActions(
                            import = { importRomaji.launch(ANY) },
                            export = if (rules.isEmpty()) null else ({ exportRomaji.launch("kanae-romaji.json") }),
                            remove = if (rules.isEmpty()) null else ({ useRomaji(emptyList()); message = null }),
                        ),
                        message, Modifier.safeDrawingPadding(),
                    )
                }
            }
        }
    }

    private fun useLetters(layout: LetterLayout?) {
        preferences.customLetters = layout
        custom = layout
    }

    private fun useRomaji(next: List<RomajiRule>) {
        preferences.romaji = next
        rules = next
    }

    private fun readLetters(uri: Uri): String {
        val table = Tables.parseLetters(read(uri))
        // 書き出したひな形の名前がそのままだと、元の並びと見分けがつかない
        val name = if (LetterLayout.BUILTIN.any { it.name == table.name }) "${table.name}(自分用)" else table.name
        useLetters(LetterLayout(name, table.rows))
        return getString(R.string.table_letters, name)
    }

    private fun readRomaji(uri: Uri): String {
        useRomaji(Tables.parseRomaji(read(uri)))
        return getString(R.string.table_rules, rules.size)
    }

    private fun read(uri: Uri) = UserDataFile.decode((contentResolver.openInputStream(uri) ?: throw IOException()).use { it.readBytes() })

    private fun write(uri: Uri, text: String): String {
        (contentResolver.openOutputStream(uri, "wt") ?: throw IOException()).use { it.write(text.toByteArray()) }
        return getString(R.string.table_saved)
    }

    private fun report(work: () -> String) {
        message = try {
            work()
        } catch (e: BadTableException) {
            if (e.line > 0) getString(R.string.table_bad_line, e.line) else getString(R.string.table_bad)
        } catch (_: IOException) {
            getString(R.string.file_failed)
        }
    }

    private companion object {
        val ANY = arrayOf("*/*")
    }
}
