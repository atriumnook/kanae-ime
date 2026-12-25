package app.kanae.ime.android

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import app.kanae.bridge.Draft
import app.kanae.bridge.Refiner
import app.kanae.bridge.ZenzRefiner
import app.kanae.bridge.ffi.ZenzException
import app.kanae.ime.Corrector
import app.kanae.ime.ZenzTrial
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors

/**
 * キーボードと設定画面で共有する変換モデル。70MB ほどあるので1つだけ読み込み、アプリが裏に回ったら手放す。
 * 読み込みも計算も、専用のスレッド1つで順番に行う。
 */
internal object SharedZenz {
    private const val MODEL = "zenz.gguf"
    /** 速さを測るときは、途中でやめさせない */
    private const val TRY_LIMIT_MS = 60_000
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "zenz") }
    private val main = Handler(Looper.getMainLooper())
    /** [worker] だけが触る */
    private var refiner: Refiner? = null
    private var isBroken = false

    private var trial: ZenzTrial? = null

    /** 設定画面の「Zenzを試す」 */
    fun trial(context: Context): ZenzTrial = trial ?: newTrial(context.applicationContext).also { trial = it }

    private fun newTrial(app: Context) = ZenzTrial(SharedEngine.get(app)) { draft, before, done ->
        run(app, {
            val start = SystemClock.elapsedRealtime()
            it.refine(draft, before, TRY_LIMIT_MS).joinToString("") to SystemClock.elapsedRealtime() - start
        }, done)
    }

    /** この APK にモデルが入っているか */
    fun isIncluded(context: Context) = MODEL in context.assets.list("").orEmpty()

    /** [work] を裏で行い、結果を画面のスレッドで [done] に渡す。モデルを使えなければ null */
    fun <T> run(context: Context, work: (Refiner) -> T, done: (T?) -> Unit) {
        val app = context.applicationContext
        worker.execute {
            val result = open(app)?.let(work)
            main.post { done(result) }
        }
    }

    /** 打ち始める前に読み込んでおく */
    fun prepare(context: Context) {
        val app = context.applicationContext
        worker.execute { open(app) }
    }

    fun release() = worker.execute {
        refiner?.close()
        refiner = null
    }

    private fun open(context: Context): Refiner? {
        refiner?.let { return it }
        // 読めないものを、打つたびに読みに行かない
        if (isBroken) return null
        return try {
            ZenzRefiner("libkanae_zenz.so", "libkanae_zenz_fast.so", unpack(context).path).also { refiner = it }
        } catch (e: IOException) {
            // 空き容量が足りないときなど。次に開いたときにやり直せる
            Log.e("Kanae", "Zenz のモデルを書き出せない", e)
            null
        } catch (e: ZenzException) {
            isBroken = true
            Log.e("Kanae", "Zenz を使えない", e)
            null
        }
    }

    /** モデルはファイルからしか読めないので、APK から取り出す。バックアップには入らない場所に置く */
    private fun unpack(context: Context): File {
        val size = context.assets.openFd(MODEL).use { it.length }
        val file = File(context.noBackupFilesDir, MODEL)
        if (file.length() == size) return file
        val part = File(context.noBackupFilesDir, "$MODEL.part")
        context.assets.open(MODEL).use { from -> part.outputStream().use(from::copyTo) }
        if (!part.renameTo(file)) throw IOException("$part を $file にできない")
        return file
    }
}

/** 設定で切ってあるときと、省電力の間は動かない */
internal class ZenzCorrector(private val context: Context, private val isEnabled: () -> Boolean) : Corrector {
    private val power = context.getSystemService(PowerManager::class.java)
    private var running: Draft? = null

    override fun start(draft: Draft, limitMs: Int, context: () -> String, done: (List<String>) -> Unit): Boolean {
        cancel()
        if (!isEnabled() || power?.isPowerSaveMode == true) return false
        running = draft
        val before = context()
        // 仮想端末は桁違いに遅い。試験のときだけ、adb で待つ時間を何倍かにする
        val patience = Settings.Global.getInt(this.context.contentResolver, "kanae_zenz_patience", 1)
        SharedZenz.run(this.context, { it.refine(draft, before, limitMs * patience) }) { surfaces ->
            // 取り消したあとの答えは捨てる
            if (running === draft) {
                running = null
                done(surfaces.orEmpty())
            }
        }
        return true
    }

    override fun cancel() {
        running?.stop()
        running = null
    }
}
