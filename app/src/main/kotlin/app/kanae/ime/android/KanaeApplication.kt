package app.kanae.ime.android

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import app.kanae.ime.CrashLog
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** 落ちたときに、端末の中へ記録を残す。送りはしない。 */
class KanaeApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        val system = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                crashLog(this).add(title(this, System.currentTimeMillis()), error)
            } catch (_: Exception) {
                // 記録できなくても、いつもどおり落とす
            }
            system?.uncaughtException(thread, error)
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_BACKGROUND) SharedZenz.release()
    }
}

/** 不具合の記録。落ちた場所の名前と、応答しなくなった日時だけを持つ */
internal object Troubles {
    private const val CLEARED = "cleared_at"
    private fun store(context: Context) = context.createDeviceProtectedStorageContext().getSharedPreferences("troubles", Context.MODE_PRIVATE)

    /** 自分で残した分と、Android が覚えている、自分では残せない落ち方 */
    fun read(context: Context): List<String> {
        val since = store(context).getLong(CLEARED, 0)
        val exits = context.getSystemService(ActivityManager::class.java)?.getHistoricalProcessExitReasons(null, 0, 20).orEmpty()
        return crashLog(context).entries + exits.filter { it.timestamp > since }.mapNotNull { exit ->
            when (exit.reason) {
                ApplicationExitInfo.REASON_ANR -> "応答しなくなった"
                ApplicationExitInfo.REASON_CRASH_NATIVE -> "変換エンジンなど、Kotlin の外で落ちた"
                else -> null
            }?.let { "${title(context, exit.timestamp)}\n$it" }
        }
    }

    fun clear(context: Context) {
        crashLog(context).clear()
        store(context).edit().putLong(CLEARED, System.currentTimeMillis()).apply()
    }
}

/** 再起動してからロックを外す前にも書けるように、端末の暗号だけで守られた場所に置く */
private fun crashLog(context: Context) = CrashLog(File(context.createDeviceProtectedStorageContext().filesDir, "crashes.txt"))

private fun title(context: Context, time: Long): String {
    val at = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(time))
    val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName
    return "$at Kanae $version / Android ${Build.VERSION.RELEASE} / ${Build.MODEL}"
}
