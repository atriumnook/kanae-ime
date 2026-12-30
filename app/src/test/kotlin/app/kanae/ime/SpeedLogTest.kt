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
        assertEquals("中央値 30 ms、95% 30 ms(2回)、完了 1、時間切れ 1、中断 0", log.text())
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
        assertEquals("AI変換(入力中): 計測データなし", lines[8])
        assertEquals("モデルの読み込み: 420 ms", lines[10])
        assertEquals("メモリ: 210 MB、起動後の最大 不明", lines[12])
        assertEquals("電池(端末全体): 計測できません(充電中)", lines.last())
    }
}
