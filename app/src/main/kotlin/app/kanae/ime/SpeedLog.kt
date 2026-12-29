package app.kanae.ime

/**
 * 実機で測った速さ。端末のメモリーの中だけに持ち、時間と回数のほかは何も覚えない。
 * 画面のスレッドだけで使う。
 */
class SpeedLog {
    /** 指が触れるか離れるかしてから、画面の描画が終わるまで */
    val touch = KeyTimer()
    /** キーの処理を始めてから、画面の描画が終わるまで。v0.12 までの「入力の遅延」と同じ測り方 */
    val drawn = KeyTimer()
    /** そのうち、変換などの処理 */
    val work = KeyTimer()
    /** 打っている間の AI変換 */
    val live = RefineLog()
    /** 空白キーで変換したあとの AI変換 */
    val space = RefineLog()
    /** AI変換のモデルを最後に読み込むのにかかった時間 */
    var loadMs: Long? = null
    /** AI変換の計算に使った CPU の時間 */
    var refineCpuMs = 0L

    /** モデルは読み込んだままなので、[loadMs] は残す */
    fun clear() {
        listOf(touch, drawn, work).forEach(KeyTimer::clear)
        listOf(live, space).forEach(RefineLog::clear)
        refineCpuMs = 0
    }

    fun report(device: DeviceState): String = buildString {
        appendLine("Kanae ${device.version} / ${device.model} / Android ${device.android} / ${device.refreshHz}Hz")
        appendLine("AI変換 ${onOff(device.usesZenz)}、ライブ変換 ${onOff(device.usesLive)}、省電力モード ${onOff(device.savesPower)}")
        appendLine("計測時間: ${device.elapsedMs / 60_000}分${device.elapsedMs / 1000 % 60}秒")
        appendLine()
        appendLine("入力の遅延(タッチから描画まで): ${touch.text()}")
        appendLine("キーの処理から描画まで: ${drawn.text()}")
        appendLine("うち変換などの処理: ${work.text()}")
        appendLine()
        appendLine("AI変換(入力中): ${live.text()}")
        appendLine("AI変換(空白キー): ${space.text()}")
        appendLine("モデルの読み込み: ${loadMs?.let { "$it ms" } ?: NONE}")
        appendLine()
        appendLine("メモリ: ${device.memoryMb} MB、起動後の最大 ${device.peakMb?.let { "$it MB" } ?: "不明"}")
        appendLine("CPU時間: ${seconds(device.cpuMs)}、うちAI変換 ${seconds(refineCpuMs)}")
        append("電池(端末全体): ${device.usedMah?.let { "$it mAh" } ?: "計測できません"}${if (device.isCharging) "(充電中)" else ""}")
    }

    private fun onOff(isOn: Boolean) = if (isOn) "オン" else "オフ"
    private fun seconds(ms: Long) = "${ms / 1000}.${ms % 1000 / 100}秒"
}

/** AI変換が終わるまでの時間と、終わり方 */
class RefineLog {
    private val times = KeyTimer()
    private var finished = 0
    private var timedOut = 0
    private var canceled = 0

    /** [ms] は頼んでから結果が届くまで。[isTimeUp] は、時間切れで途中まで替えた */
    fun add(ms: Long, isTimeUp: Boolean) {
        times.add(ms)
        if (isTimeUp) timedOut++ else finished++
    }

    /** 次のキーが押されたのでやめた */
    fun cancel() { canceled++ }

    fun clear() {
        times.clear()
        finished = 0
        timedOut = 0
        canceled = 0
    }

    fun text(): String = if (finished + timedOut + canceled == 0) NONE else "${times.text()}、完了 $finished、時間切れ $timedOut、中断 $canceled"
}

/** 計測結果に添える、端末とアプリの状態 */
data class DeviceState(
    val version: String,
    val model: String,
    val android: String,
    val refreshHz: Int,
    val usesZenz: Boolean,
    val usesLive: Boolean,
    val savesPower: Boolean,
    /** ここから下の量は、計測を始めてからの分 */
    val elapsedMs: Long,
    val cpuMs: Long,
    /** 画面やほかのアプリの分も含む */
    val usedMah: Int?,
    val isCharging: Boolean,
    val memoryMb: Int,
    val peakMb: Int?,
)

private const val NONE = "計測データなし"

private fun KeyTimer.text() = summary()?.let { "中央値 ${it.median} ms、95% ${it.slow} ms(${it.count}回)" } ?: NONE
