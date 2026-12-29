package app.kanae.ime

import java.io.File
import java.io.IOException

/**
 * 落ちたときの記録。端末の中だけに、新しいものから [KEEP] 件を持つ。
 * 例外の説明文には打った文字が入りうるので、例外の種類と、落ちた場所の名前だけを残す。
 */
class CrashLog(private val file: File) {
    val entries: List<String>
        get() = try { file.readText().split(GAP).filter { it.isNotBlank() } } catch (_: IOException) { emptyList() }

    /** [title] は、日時と版 */
    fun add(title: String, error: Throwable) {
        file.parentFile?.mkdirs()
        file.writeText((listOf("$title\n${trace(error)}") + entries).take(KEEP).joinToString(GAP))
    }

    fun clear() { file.delete() }

    companion object {
        const val KEEP = 5
        private const val FRAMES = 25
        private const val CAUSES = 4
        private const val GAP = "\n\n"

        internal fun trace(error: Throwable): String = generateSequence(error) { it.cause }.take(CAUSES).joinToString("\n原因: ") { one ->
            val shown = one.stackTrace.take(FRAMES).joinToString("") { "\n  $it" }
            one.javaClass.name + shown
        }
    }
}
