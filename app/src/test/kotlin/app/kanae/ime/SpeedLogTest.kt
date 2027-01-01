package app.kanae.ime

import org.junit.Assert.assertEquals
import org.junit.Test

class SpeedLogTest {
    private val device = DeviceState(
        version = "1.0", model = "SM-TEST", android = "15", refreshHz = 120, usesZenz = true, usesLive = false, savesPower = false,
        elapsedMs = 125_000, cpuMs = 12_340, usedMah = 21, isCharging = false, memoryMb = 210, peakMb = 260,
    )

    @Test fun `計測結果を1つの文にまとめる`() {
        val log = SpeedLog()
        log.touch.add(18)
        log.drawn.add(14)
        log.work.add(3)
        log.live.add(330, isTimeUp = false)
        log.live.cancel()
        log.space.add(301, isTimeUp = true)
        log.loadMs = 420
        log.refineCpuMs = 2_050
        assertEquals(
            """
            Kanae 1.0 / SM-TEST / Android 15 / 120Hz
            AI変換 オン、ライブ変換 オフ、省電力モード オフ
            計測時間: 2分5秒

            入力の遅延(タッチから描画まで): 中央値 18 ms、95% 18 ms(1回)
            うち開いて最初の1回: 計測データなし
            うちAI変換の計算中: 計測データなし
            うちそれ以外: 計測データなし
            キーの処理から描画まで: 中央値 14 ms、95% 14 ms(1回)
            うち変換などの処理: 中央値 3 ms、95% 3 ms(1回)

            AI変換(入力中): 中央値 330 ms、95% 330 ms(1回)、完了 1、時間切れ 0、中断 1
            AI変換(空白キー): 中央値 301 ms、95% 301 ms(1回)、完了 0、時間切れ 1、中断 0
            モデルの読み込み: 420 ms

            メモリ: 210 MB、起動後の最大 260 MB
            CPU時間: 12.3秒、うちAI変換 2.0秒
            電池(端末全体): 21 mAh
            """.trimIndent(),
            log.report(device),
        )
    }

    @Test fun `AI変換の回数は、終わり方が違っても数え、リセットすると0から`() {
        val log = RefineLog()
        log.add(10, isTimeUp = false)
        log.add(30, isTimeUp = true)
        assertEquals("中央値 10 ms、95% 30 ms(2回)、完了 1、時間切れ 1、中断 0", log.text())
        log.clear()
        log.cancel()
        assertEquals("計測データなし、完了 0、時間切れ 0、中断 1", log.text())
    }

    @Test fun `リセットしても、モデルの読み込みの時間は残す`() {
        val log = SpeedLog()
        log.touch.add(18)
        log.live.cancel()
        log.loadMs = 420
        log.clear()
        val lines = log.report(device.copy(usedMah = null, isCharging = true, peakMb = null)).lines()
        assertEquals("入力の遅延(タッチから描画まで): 計測データなし", lines[4])
        assertEquals("AI変換(入力中): 計測データなし", lines[11])
        assertEquals("モデルの読み込み: 420 ms", lines[13])
        assertEquals("メモリ: 210 MB、起動後の最大 不明", lines[15])
        assertEquals("電池(端末全体): 計測できません(充電中)", lines.last())
    }

    private fun line(log: SpeedLog, name: String, state: DeviceState = device) = log.report(state).lines().single { it.startsWith(name) }

    @Test fun `件数が少なくても、半分と95パーセントが収まる一番小さい値になる`() {
        // 並べた数の、半分と95パーセントを切り上げた番目
        for (n in 1..300) {
            val timer = KeyTimer()
            (1L..n).shuffled(kotlin.random.Random(n)).forEach(timer::add)
            val sorted = (1L..n).toList()
            fun smallest(percent: Int) = sorted.first { limit -> sorted.count { it <= limit } * 100 >= n * percent }
            assertEquals("$n 件", KeyTimer.Summary(n, smallest(50), smallest(95)), timer.summary())
        }
    }

    @Test fun `5分続けて打っても、初めの分まで数える`() {
        val log = SpeedLog()
        // 初めの1割だけ遅い。最近の200回だけを見ると、遅かったことがわからない
        repeat(200) { log.touch.add(90) }
        repeat(1_800) { log.touch.add(10) }
        assertEquals("入力の遅延(タッチから描画まで): 中央値 10 ms、95% 90 ms(2000回)", line(log, "入力の遅延"))
    }

    @Test fun `覚える上限を超えたら、古いものから忘れる`() {
        val timer = KeyTimer(keep = 3)
        listOf(100L, 1, 2, 3).forEach(timer::add)
        assertEquals(KeyTimer.Summary(3, 2, 3), timer.summary())
    }

    @Test fun `タッチと処理と描画の時間を、それぞれの始まりから測る`() {
        val log = SpeedLog()
        log.worked(startedAt = 105, touchedAt = 100, endedAt = 108, isRefining = false)(130)
        // 外付けキーボードや長押しのくり返しは、タッチの時刻がない
        log.worked(startedAt = 200, touchedAt = null, endedAt = 201, isRefining = false)(210)
        assertEquals(KeyTimer.Summary(1, 30, 30), log.touch.summary())
        assertEquals(KeyTimer.Summary(2, 10, 25), log.drawn.summary())
        assertEquals(KeyTimer.Summary(2, 1, 3), log.work.summary())
    }

    @Test fun `描画の前にキーボードを閉じたら、次に開くまでの時間を遅延に数えない`() {
        val log = SpeedLog()
        val onDrawn = log.worked(startedAt = 105, touchedAt = 100, endedAt = 108, isRefining = false)
        log.closed()
        onDrawn(60_000)
        assertEquals(null, log.touch.summary())
        assertEquals(null, log.drawn.summary())
        log.worked(startedAt = 60_005, touchedAt = 60_000, endedAt = 60_006, isRefining = false)(60_020)
        assertEquals(KeyTimer.Summary(1, 20, 20), log.touch.summary())
    }

    @Test fun `リセットの前に押したキーは、リセットしたあとの結果に入れない`() {
        val log = SpeedLog()
        val onDrawn = log.worked(startedAt = 105, touchedAt = 100, endedAt = 108, isRefining = false)
        log.clear()
        onDrawn(130)
        assertEquals(null, log.touch.summary())
        assertEquals(null, log.drawn.summary())
    }

    @Test fun `閉じるのとリセットがどう重なっても、その前に押したキーは数えない`() {
        val steps = listOf<SpeedLog.() -> Unit>({ closed() }, { clear() })
        for (first in steps) for (second in steps) {
            val log = SpeedLog()
            val onDrawn = log.worked(startedAt = 105, touchedAt = 100, endedAt = 108, isRefining = false)
            log.first()
            log.second()
            onDrawn(60_000)
            assertEquals(null, log.touch.summary())
            assertEquals(null, log.drawn.summary())
        }
    }

    /** 入力の遅延の、場面ごとの回数と時間。開いて最初の1回、AI変換の計算中、それ以外の順 */
    private fun kinds(log: SpeedLog) = listOf("うち開いて", "うちAI変換の", "うちそれ以外").map { line(log, it).substringAfter(": ") }
    private fun once(ms: Int) = "中央値 $ms ms、95% $ms ms(1回)"
    private val none = "計測データなし"

    private fun SpeedLog.type(ms: Long, isRefining: Boolean = false, touchedAt: Long? = 100) =
        worked(startedAt = 100, touchedAt, endedAt = 101, isRefining)(100 + ms)

    @Test fun `入力の遅延を、開いて最初の1回、AI変換の計算中、それ以外に分ける`() {
        val log = SpeedLog()
        log.opened()
        log.type(90)
        log.type(50, isRefining = true)
        log.type(20)
        assertEquals(listOf(once(90), once(50), once(20)), kinds(log))
        assertEquals(KeyTimer.Summary(3, 50, 90), log.touch.summary())
        log.clear()
        assertEquals(listOf(none, none, none), kinds(log))
    }

    @Test fun `最初の1回が計算と重なったら、最初の1回だけに数える`() {
        val log = SpeedLog()
        log.opened()
        log.type(90, isRefining = true)
        assertEquals(listOf(once(90), none, none), kinds(log))
    }

    @Test fun `開き直すたびに、最初の1回を数える`() {
        val log = SpeedLog()
        repeat(2) { log.opened(); log.type(90); log.type(20); log.closed() }
        assertEquals(listOf("中央値 90 ms、95% 90 ms(2回)", none, "中央値 20 ms、95% 20 ms(2回)"), kinds(log))
    }

    @Test fun `開いてから計測をリセットしても、次のキーが最初の1回になる`() {
        val log = SpeedLog()
        log.opened()
        log.clear()
        log.type(90)
        assertEquals(listOf(once(90), none, none), kinds(log))
    }

    @Test fun `タッチでないキーは場面に数えないが、そのあとのキーは最初の1回ではない`() {
        val log = SpeedLog()
        log.opened()
        log.type(90, touchedAt = null)
        log.type(20)
        assertEquals(listOf(none, none, once(20)), kinds(log))
    }

    @Test fun `場面は、描画が終わったときではなく、キーを押したときで決まる`() {
        val log = SpeedLog()
        log.opened()
        val first = log.worked(startedAt = 100, touchedAt = 100, endedAt = 101, isRefining = false)
        val second = log.worked(startedAt = 110, touchedAt = 110, endedAt = 111, isRefining = true)
        first(190)
        second(160)
        assertEquals(listOf(once(90), once(50), none), kinds(log))
    }

    @Test fun `電池の減りは、充電の影響を受けない値だけを出す`() {
        fun battery(used: Int?, isCharging: Boolean) = line(SpeedLog(), "電池", device.copy(usedMah = used, isCharging = isCharging)).substringAfter(": ")
        assertEquals("21 mAh", battery(21, false))
        assertEquals("0 mAh", battery(0, false))
        assertEquals("計測できません", battery(null, false))
        // 途中で充電すると、減りが負になる
        assertEquals("計測できません(途中で充電)", battery(-5, false))
        for (used in listOf(21, 0, -5, null)) assertEquals("計測できません(充電中)", battery(used, true))
    }

    @Test fun `計測時間とCPU時間は、桁の境目でも正しい`() {
        fun time(ms: Long) = line(SpeedLog(), "計測時間", device.copy(elapsedMs = ms)).substringAfter(": ")
        assertEquals(listOf("0分0秒", "0分59秒", "1分0秒", "60分0秒"), listOf(999L, 59_999, 60_000, 3_600_000).map(::time))
        fun cpu(ms: Long) = line(SpeedLog(), "CPU時間", device.copy(cpuMs = ms)).substringAfter(": ").substringBefore("、")
        assertEquals(listOf("0.0秒", "0.9秒", "1.0秒", "61.2秒"), listOf(99L, 999, 1_000, 61_299).map(::cpu))
    }

    @Test fun `AI変換は、終わり方の組み合わせごとに数える`() {
        for (finished in 0..2) for (timedOut in 0..2) for (canceled in 0..2) {
            val log = RefineLog()
            repeat(finished) { log.add(100, isTimeUp = false) }
            repeat(timedOut) { log.add(100, isTimeUp = true) }
            repeat(canceled) { log.cancel() }
            val times = if (finished + timedOut == 0) "計測データなし" else "中央値 100 ms、95% 100 ms(${finished + timedOut}回)"
            val expected = if (finished + timedOut + canceled == 0) times else "$times、完了 $finished、時間切れ $timedOut、中断 $canceled"
            assertEquals(expected, log.text())
            log.clear()
            assertEquals("計測データなし", log.text())
            // 消し残しは、次の1回を足すと見える
            log.add(7, isTimeUp = false)
            assertEquals("中央値 7 ms、95% 7 ms(1回)、完了 1、時間切れ 0、中断 0", log.text())
        }
    }
}
