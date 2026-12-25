package app.kanae.ime.android

import android.content.Context
import android.util.Log
import app.kanae.bridge.InputEngine
import app.kanae.bridge.RustInputEngine
import java.io.File

/**
 * キーボードと設定画面で共有する変換エンジン。
 * Mozc は学習の置き場所をプロセスに1つしか持てないので、1つだけ作り、閉じずに使い続ける。
 * どちらの画面もメインスレッドからしか使わない。
 */
internal object SharedEngine {
    private var engine: InputEngine? = null

    fun get(context: Context): InputEngine = engine ?: open(context.applicationContext).also { engine = it }

    private fun open(context: Context): InputEngine {
        // ほかのアプリからは読めない、アプリ専用の領域。バックアップの対象からも外してある
        val profile = File(context.filesDir, "mozc").apply { mkdirs() }
        return RustInputEngine.withMozc("libkanae_mozc.so", profile.path) { Log.e("Kanae", "Mozc を使えない", it) }
    }
}
