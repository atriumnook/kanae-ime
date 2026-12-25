package app.kanae.ime

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CrashLogTest {
    @get:Rule val folder = TemporaryFolder()
    private val file by lazy { File(folder.root, "logs/crashes.txt") }
    private val log by lazy { CrashLog(file) }

    @Test fun `打った文字が入りうる説明文は残さない`() {
        log.add("12月25日", IllegalStateException("ひみつ", IndexOutOfBoundsException("もっとひみつ")))
        val saved = file.readText()
        assertFalse(saved.contains("ひみつ"))
        assertTrue(saved.startsWith("12月25日\njava.lang.IllegalStateException\n"))
        assertTrue(saved.contains("原因: java.lang.IndexOutOfBoundsException"))
        assertTrue(saved.contains("CrashLogTest"))
    }

    @Test fun `新しいものから決まった数だけ残す`() {
        repeat(CrashLog.KEEP + 2) { log.add("$it 回目", RuntimeException()) }
        val titles = CrashLog(file).entries.map { it.lineSequence().first() }
        assertEquals((CrashLog.KEEP + 1 downTo 2).map { "$it 回目" }, titles)
    }

    @Test fun `記録がなければ空で、消せば空に戻る`() {
        assertEquals(emptyList<String>(), log.entries)
        log.add("1回目", RuntimeException())
        log.clear()
        assertEquals(emptyList<String>(), log.entries)
    }
}
