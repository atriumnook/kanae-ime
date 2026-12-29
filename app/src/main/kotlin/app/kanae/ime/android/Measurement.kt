package app.kanae.ime.android

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.BatteryManager
import android.os.Build
import android.os.Debug
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.view.Display
import app.kanae.ime.DeviceState
import app.kanae.ime.SpeedLog
import java.io.File
import java.io.IOException
import kotlin.math.roundToInt

/** 実機での速さ、メモリ、電池の計測。端末の外へは送らず、アプリが止まると消える。画面のスレッドだけで使う */
internal object Measurement {
    val log = SpeedLog()
    private var start: Mark? = null

    private class Mark(val at: Long, val cpuMs: Long, val chargeUah: Int?)

    /** キーボードを初めて使うときに呼ぶ。測り始めていれば何もしない */
    fun begin(context: Context) { if (start == null) start = mark(context) }

    fun restart(context: Context) {
        log.clear()
        start = mark(context)
    }

    fun report(context: Context): String {
        val preferences = KeyboardPreferences(context)
        val now = mark(context)
        val from = start ?: now
        val memory = Debug.MemoryInfo().also(Debug::getMemoryInfo)
        return log.report(
            DeviceState(
                version = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty(),
                model = Build.MODEL,
                android = Build.VERSION.RELEASE,
                refreshHz = context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)?.refreshRate?.roundToInt() ?: 0,
                usesZenz = preferences.zenz,
                usesLive = preferences.live.enabled,
                savesPower = context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true,
                elapsedMs = now.at - from.at,
                cpuMs = now.cpuMs - from.cpuMs,
                usedMah = if (from.chargeUah == null || now.chargeUah == null) null else (from.chargeUah - now.chargeUah) / 1000,
                isCharging = context.getSystemService(BatteryManager::class.java)?.isCharging == true,
                memoryMb = memory.totalPss / 1024,
                peakMb = peakMb(),
            ),
        )
    }

    private fun mark(context: Context) = Mark(
        SystemClock.elapsedRealtime(), Process.getElapsedCpuTime(),
        // 電池の残量。測れない端末では 0 か負の値になる
        context.getSystemService(BatteryManager::class.java)?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)?.takeIf { it > 0 },
    )

    /** 共有のメモリも数えるので、いまの使用量より大きめに出る */
    private fun peakMb(): Int? = try {
        File("/proc/self/status").useLines { lines ->
            lines.firstOrNull { it.startsWith("VmHWM:") }?.filter(Char::isDigit)?.toIntOrNull()?.div(1024)
        }
    } catch (_: IOException) {
        null
    }
}
