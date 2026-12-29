package app.kanae.ime.android

import android.content.Context
import android.util.Log
import app.kanae.bridge.InputEngine
import app.kanae.bridge.RustInputEngine
import app.kanae.ime.UserData
import app.kanae.ime.UserStore
import java.io.File

/**
 * キーボードと設定画面で共有する変換エンジン。
 * Mozc は学習の置き場所をプロセスに1つしか持てないので、1つだけ作り、閉じずに使い続ける。
 * どちらの画面もメインスレッドからしか使わない。
 */
internal object SharedEngine {
    private var engine: InputEngine? = null
    private var store: UserStore? = null
    private var locked: InputEngine? = null

    fun get(context: Context): InputEngine = engine ?: if (context.isLocked()) forLocked() else open(context.applicationContext).also {
        engine = it
        // エンジンは単語を保存しないので、開くたびに渡す
        teach(it, userStore(context).data)
        val preferences = KeyboardPreferences(context.applicationContext)
        it.setRomajiRules(preferences.romaji)
        it.setLoose(preferences.omitMarks)
    }

    /**
     * 再起動してからロックを外すまでの間に使う。打つのはほぼロックのパスワードだけで、学習も登録した語も読めない。
     * Mozc は学習の置き場所をあとから変えられないので、ここでは開かず、組み込みの小さな辞書にする。
     */
    private fun forLocked(): InputEngine = locked ?: RustInputEngine().also { it.setPrivate(true); locked = it }

    /** 自分で登録した単語、定型文、固定した候補。変えると、すぐ変換に使われる */
    fun userStore(context: Context): UserStore = store ?: UserStore(File(context.applicationContext.filesDir, "words.tsv")) { data ->
        engine?.let { teach(it, data) }
    }.also { store = it }

    private fun teach(engine: InputEngine, data: UserData) {
        engine.setWords(data.words)
        engine.setPhrases(data.phrases)
        engine.setPins(data.pins)
    }

    private fun open(context: Context): InputEngine {
        // ほかのアプリからは読めない、アプリ専用の領域。バックアップの対象からも外してある
        val profile = File(context.filesDir, "mozc").apply { mkdirs() }
        return RustInputEngine.withMozc("libkanae_mozc.so", profile.path) { Log.e("Kanae", "Mozc を使えない", it) }
    }
}
