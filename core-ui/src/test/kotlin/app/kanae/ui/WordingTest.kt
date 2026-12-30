package app.kanae.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 画面に出す名前が、場所によって変わらないか */
class WordingTest {
    /** 使わない言い方と、代わりに使う名前。名前は Gboard や端末の設定に合わせてある */
    private val replaced = mapOf(
        "コピーした文" to "クリップボード",
        "コピー履歴" to "クリップボード履歴",
        "浮かせ" to "フローティング",
        "片手で" to "片手モード",
        "両手で持" to "両手持ち",
        "フル配列" to "分割を解除",
    )

    /** ソースの文字列。注釈は含めない */
    private fun literals(): List<Pair<String, String>> {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { it.resolve("core-ui/src/main/kotlin").isDirectory }
        val literal = Regex("\"((?:[^\"\\\\\\n]|\\\\.)*)\"")
        return listOf("core-ui", "app").flatMap { module ->
            root.resolve("$module/src/main/kotlin").walk().filter { it.extension == "kt" }.flatMap { file ->
                file.readLines().map { it.trim() }.filterNot { it.startsWith("//") || it.startsWith("*") || it.startsWith("/*") }
                    .flatMap { line -> literal.findAll(line).map { file.name to it.groupValues[1] } }
            }
        }
    }

    @Test fun `画面と読み上げに、使わないと決めた言い方がない`() {
        val all = literals()
        assertTrue("集めた文字列が少なすぎる: ${all.size}", all.size > 300)
        assertTrue("設定画面の文字列がない", all.any { it.second == "クリップボード履歴" })
        val wrong = all.flatMap { (file, text) -> replaced.filterKeys { it in text }.map { (_, name) -> "$file「$text」→「$name」" } }
        assertEquals(emptyList<String>(), wrong)
    }

    @Test fun `ツールの読み上げには、画面に出る名前が入っている`() {
        val seen = mutableSetOf<Tool>()
        val wrong = mutableSetOf<String>()
        val switch = listOf(false, true)
        for (layout in KeyboardLayout.entries) for (isTablet in switch) for (canFloat in switch) for (isFloating in switch) for (pane in Pane.entries) {
            val state = KeyboardUiState(layout = layout, isTablet = isTablet, canFloat = canFloat, isFloating = isFloating, pane = pane)
            for (hand in Hand.entries) for (tabletHold in switch) for (tool in Tool.entries) {
                val item = state.itemOf(tool, TypingSettings(hand = hand, tabletHold = tabletHold)) ?: continue
                seen += tool
                if (item.label.split("・").any { it !in item.description }) wrong += "${item.label}: ${item.description}"
            }
        }
        assertEquals(Tool.entries.toSet(), seen)
        assertEquals(emptySet<String>(), wrong)
    }
}
