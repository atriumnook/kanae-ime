package app.kanae.ime.android

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.kanae.bridge.Draft
import app.kanae.bridge.Refiner
import app.kanae.bridge.ZenzRefiner
import app.kanae.bridge.ffi.ZenzException
import app.kanae.ime.Corrector
import app.kanae.ime.KeyboardController
import app.kanae.ime.RefineLog
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors

/**
 * キーボードと設定画面で共有する変換モデル nagamochi。80MB ほどあるので1つだけ読み込み、アプリが裏に回ったら手放す。
 * 読み込みも計算も、専用のスレッド1つで順番に行う。
 */
internal object SharedZenz {
    private const val MODEL = "nagamochi.gguf"
    /** v0.10 までに取り出してある、前のモデル */
    private const val OLD_MODEL = "zenz.gguf"
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "zenz") }
    private val main = Handler(Looper.getMainLooper())
    /** [worker] だけが触る */
    private var refiner: Refiner? = null
    /** モデルを読めなかった。設定画面に出す */
    var isBroken by mutableStateOf(false)
        private set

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
            val start = SystemClock.elapsedRealtime()
            ZenzRefiner("libkanae_zenz.so", "libkanae_zenz_fast.so", unpack(context).path).also {
                refiner = it
                val ms = SystemClock.elapsedRealtime() - start
                main.post { Measurement.log.loadMs = ms }
            }
        } catch (e: IOException) {
            // 空き容量が足りないときなど。次に開いたときにやり直せる
            Log.e("Kanae", "変換モデルを書き出せない", e)
            null
        } catch (e: ZenzException) {
            isBroken = true
            Log.e("Kanae", "変換モデルを使えない", e)
            null
        }
    }

    /** モデルはファイルからしか読めないので、APK から取り出す。バックアップには入らない場所に置く */
    private fun unpack(context: Context): File {
        File(context.noBackupFilesDir, OLD_MODEL).delete()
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
    val isRunning get() = running != null
    /** [running] の時間を記録する先 */
    private var log: RefineLog? = null

    override fun start(draft: Draft, limitMs: Int, context: () -> String, done: (List<String>) -> Unit): Boolean {
        cancel()
        if (!isEnabled() || power?.isPowerSaveMode == true) return false
        running = draft
        val before = context()
        // 仮想端末は桁違いに遅い。試験のときだけ、adb で待つ時間を何倍かにする
        val patience = Settings.Global.getInt(this.context.contentResolver, "kanae_zenz_patience", 1)
        val limit = limitMs * patience
        val log = with(Measurement.log) { if (limitMs == KeyboardController.CONVERTING_LIMIT_MS) space else live }.also { this.log = it }
        val start = SystemClock.elapsedRealtime()
        SharedZenz.run(this.context, { timed { it.refine(draft, before, limit) } }) { answer ->
            if (answer != null) Measurement.log.refineCpuMs += answer.cpuMs
            // 取り消したあとの答えは捨てる
            if (running === draft) {
                running = null
                if (answer != null) log.add(SystemClock.elapsedRealtime() - start, isTimeUp = answer.ms >= limit)
                done(answer?.surfaces.orEmpty())
            }
        }
        return true
    }

    override fun cancel() {
        running?.let {
            it.stop()
            log?.cancel()
        }
        running = null
    }

    private class Answer(val surfaces: List<String>, val ms: Long, val cpuMs: Long)

    /** 計算は、llama.cpp がそのつど作る複数のスレッドで進む。このスレッドだけを見ると少なく出るので、アプリ全体の CPU の時間を見る */
    private fun timed(work: () -> List<String>): Answer {
        val start = SystemClock.elapsedRealtime()
        val cpu = Process.getElapsedCpuTime()
        val surfaces = work()
        return Answer(surfaces, SystemClock.elapsedRealtime() - start, Process.getElapsedCpuTime() - cpu)
    }
}
