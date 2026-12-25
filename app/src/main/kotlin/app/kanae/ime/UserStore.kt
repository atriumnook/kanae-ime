package app.kanae.ime

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.io.FileOutputStream

/** 登録した単語と定型文を [file] に置く。変えるたびに保存し、[onChange] で変換エンジンへ伝える。 */
class UserStore(private val file: File, private val onChange: (UserData) -> Unit) {
    private var current by mutableStateOf(if (file.exists()) UserDataFile.parse(file.readText()).data else UserData())

    var data: UserData
        get() = current
        set(value) {
            if (value == current) return
            save(value)
            current = value
            onChange(value)
        }

    /** 途中で落ちても前の内容が残るよう、別の名前で書いてから置き換える */
    private fun save(data: UserData) {
        val next = File(file.path + ".new")
        FileOutputStream(next).use {
            it.write(UserDataFile(data).encode().toByteArray())
            it.fd.sync()
        }
        check(next.renameTo(file)) { "単語と定型文を保存できない" }
    }
}
