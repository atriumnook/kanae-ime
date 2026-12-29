package app.kanae.ime

import app.kanae.bridge.Phrase
import app.kanae.bridge.Pin
import app.kanae.bridge.UserWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.nio.file.Files

class UserDataTest {
    private val data = UserData(
        listOf(UserWord("かなえ", "Kanae", "固有名詞"), UserWord("けんしゅう", "検収", "名詞サ変")),
        listOf(Phrase("お世話になっております。\n叶です。", "おせわ"), Phrase("C:\\new\tタブ")),
        listOf(Pin("きょう", "京")),
    )

    @Test fun `書き出したものを読み込むと元に戻る`() {
        val settings = mapOf("haptics" to "false", "romaji" to "{\n\t\"a\": \"\\\\n\"}")
        val read = UserDataFile.parse(UserDataFile(data, settings).encode())
        assertEquals(data, read.data)
        assertEquals(settings, read.settings)
        assertEquals(0, read.skippedLines)
    }

    @Test fun `Google 日本語入力と Microsoft IME の書き出しを読む`() {
        val read = UserDataFile.parse("!Microsoft IME Dictionary Tool\r\n# 見出し\r\nよみ\t語\t名詞\tコメント\r\nひんしなし\t品詞なし\r\n\r\nこわれた行\r\n")
        assertEquals(listOf(UserWord("よみ", "語"), UserWord("ひんしなし", "品詞なし")), read.data.words)
        assertEquals(1, read.skippedLines)
    }

    @Test fun `UTF-16 でも BOM 付きの UTF-8 でも読む`() {
        val text = "よみ\t語\t名詞"
        assertEquals(text, UserDataFile.decode(byteArrayOf(-1, -2) + text.toByteArray(Charsets.UTF_16LE)))
        assertEquals(text, UserDataFile.decode(byteArrayOf(-2, -1) + text.toByteArray(Charsets.UTF_16BE)))
        assertEquals(text, UserDataFile.decode("\uFEFF$text".toByteArray()))
        assertEquals(text, UserDataFile.decode(text.toByteArray()))
    }

    @Test fun `足し合わせても同じものは増えない`() {
        assertEquals(data, data + data)
        assertEquals(data.size + 1, (data + UserData(listOf(UserWord("かなえ", "叶")))).size)
    }

    @Test fun `保存したものは次に開いても残り、変えたときだけ伝える`() {
        val file = File(Files.createTempDirectory("kanae").toFile(), "words.tsv")
        val told = mutableListOf<UserData>()
        val store = UserStore(file) { told += it }
        assertEquals(UserData(), store.data)
        store.data = data
        store.data = data
        assertEquals(listOf(data), told)
        assertEquals(data, UserStore(file) {}.data)
    }

    @Test fun `コピーした文は新しい順に20件まで、決めた時間だけ覚える`() {
        var now = 0L
        val clips = ClipHistory { now }
        clips.add("古い")
        now += 30 * 60_000
        repeat(3) { clips.add("文$it") }
        clips.add("文0"); clips.add("  "); clips.add("x".repeat(20_000))
        assertEquals(listOf("文0", "文2", "文1", "古い"), clips.texts)
        now += 30 * 60_000
        assertEquals(listOf("文0", "文2", "文1"), clips.texts)
        clips.keepHours = 6
        now += 5 * 60 * 60_000
        assertEquals(listOf("文0", "文2", "文1"), clips.texts)
        clips.keepHours = 1
        assertEquals(emptyList<String>(), clips.texts)
        repeat(30) { clips.add("$it") }
        assertEquals(20, clips.texts.size)
    }

    @Test fun `速さは半分と95パーセントの値にまとめる`() {
        val timer = KeyTimer()
        assertNull(timer.summary())
        (1L..100L).forEach(timer::add)
        assertEquals(KeyTimer.Summary(100, 51, 96), timer.summary())
        repeat(500) { timer.add(7) }
        assertEquals(KeyTimer.Summary(200, 7, 7), timer.summary())
        timer.clear()
        assertNull(timer.summary())
    }
}
