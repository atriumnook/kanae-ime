package app.kanae.ui

import app.kanae.ui.Direction.DOWN
import app.kanae.ui.Direction.LEFT
import app.kanae.ui.Direction.RIGHT
import app.kanae.ui.Direction.UP
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FlickTest {
    /** 「か」を押したまま、[points] を順に結んで動かし、離したときに入る字 */
    private fun trace(vararg points: Pair<Int, Int>, key: FlickKey = KANA_KEYS[0][1]): String {
        val trace = FlickTrace(16f, marks = true)
        var text = trace.text(key, 0f, 0f)
        for ((from, to) in (listOf(0 to 0) + points).zipWithNext()) for (i in 1..8) {
            text = trace.text(key, from.first + (to.first - from.first) * i / 8f, from.second + (to.second - from.second) * i / 8f)
        }
        return text
    }

    @Test fun `斜めや弓なりに払っても、濁らない`() {
        assertEquals("ききき", trace(-55 to 24) + trace(-66 to 24) + trace(-20 to 2, -40 to 10, -55 to 25))
        assertEquals("くけこ", trace(20 to -60) + trace(60 to -28) + trace(-22 to 55))
    }

    @Test fun `押した所の手前で止めても、行き過ぎても、戻せば濁る`() {
        assertEquals("ががが", trace(-50 to 0, -18 to 4) + trace(-50 to 0, 10 to 18) + trace(0 to -40, 3 to 0))
    }

    @Test fun `直角に曲げると、払った字が濁る`() {
        assertEquals("ぎぐげご", trace(-40 to 4, -36 to 34) + trace(0 to -40, 30 to -44) + trace(40 to 0, 44 to -30) + trace(0 to 40, -30 to 40))
    }

    @Test fun `タップのぶれや、離すときの小さな戻りでは濁らず、払い直した向きの字になる`() {
        assertEquals("かきこ", trace(-19 to 3, -3 to 2) + trace(-50 to 0, -38 to 3) + trace(-40 to 0, 0 to 45))
    }

    /** 人の指の動きのまね。長さ、向きのずれ(度)、弓なり(度)、離すときの戻り(割合)を総当たりにする */
    private fun strokes(length: IntProgression, lean: IntProgression, bow: IntProgression, back: List<Float>) = sequence {
        for (l in length) for (a in lean) for (b in bow) for (r in back) if (a + b in -30..30) yield(listOf(l.toFloat(), a.toFloat(), b.toFloat(), r))
    }

    private fun point(direction: Direction, length: Float, degrees: Float): Pair<Int, Int> {
        val base = when (direction) { LEFT -> 180.0; UP -> 270.0; RIGHT -> 0.0; DOWN -> 90.0 }
        val angle = Math.toRadians(base + degrees)
        return (length * Math.cos(angle)).toInt() to (length * Math.sin(angle)).toInt()
    }

    @Test fun `長さと傾きと弓なりと戻りを総当たりにしても、払っただけなら濁らない`() {
        val key = KANA_KEYS[0][1]
        val wrong = Direction.entries.flatMap { d ->
            strokes(20..100 step 8, -28..28 step 7, -16..16 step 8, listOf(0f, 0.15f, 0.3f)).mapNotNull { (length, lean, bow, back) ->
                val end = point(d, length, lean + bow)
                val typed = trace(
                    point(d, length * 0.5f, lean), end, (end.first * (1 - back)).toInt() to (end.second * (1 - back)).toInt(),
                )
                if (typed == key[d]) null else "$d 長さ$length 傾き$lean 弓$bow 戻り$back: $typed"
            }
        }
        assertEquals(wrong.take(10).joinToString("\n"), 0, wrong.size)
    }

    @Test fun `長さと傾きと止める所を総当たりにしても、戻せば濁る`() {
        val wrong = Direction.entries.flatMap { d ->
            strokes(32..80 step 8, -28..28 step 14, -14..14 step 7, listOf(-0.2f, 0f, 0.2f, 0.35f)).mapNotNull { (length, lean, bow, rest) ->
                val typed = trace(point(d, length * 0.5f, lean), point(d, length, lean + bow), point(d, length * rest, lean))
                if (typed == "が") null else "$d 長さ$length 傾き$lean 弓$bow 止める所$rest: $typed"
            }
        }
        assertEquals(wrong.take(10).joinToString("\n"), 0, wrong.size)
    }

    @Test fun `短く払って離すときに少し戻っても、払った字`() {
        for (marks in listOf(true, false)) {
            val trace = FlickTrace(16f, marks)
            val key = KANA_KEYS[0][1]
            assertEquals("か", trace.text(key, -8f, 0f))
            assertEquals("き", trace.text(key, -20f, 1f))
            assertEquals("き", trace.text(key, -14f, 1f))
            assertEquals("か", trace.text(key, -8f, 1f))
        }
    }

    /** 点を結ばずに、決めた位置だけを渡す。左へ払った向きと、それに直角な向き(下)の距離 */
    private fun leftward(vararg points: Pair<Float, Float>, marks: Boolean = true): String {
        val trace = FlickTrace(16f, marks)
        var text = ""
        for ((along, across) in points) text = trace.text(KANA_KEYS[0][1], -along, across)
        return text
    }

    @Test fun `判定の境目ちょうど`() {
        // 離すときの戻りは、いちばん遠い所の半分より手前まで
        assertEquals("か" to "き", leftward(20f to 0f, 10f to 0f, marks = false) to leftward(20f to 0f, 10.5f to 0f, marks = false))
        // 濁点を見始めるのは、しきい値の1.5倍から
        assertEquals("が" to "か", leftward(24f to 0f, 0f to 0f) to leftward(23.5f to 0f, 0f to 0f))
        // 戻したとみなすのは、払った長さの4割まで、横のずれは6割まで
        assertEquals("が" to "き", leftward(40f to 0f, 16f to 0f) to leftward(40f to 0f, 16.5f to 0f))
        assertEquals("が" to "こ", leftward(40f to 25f, 0f to 24f) to leftward(40f to 25f, 0f to 24.5f))
        // 曲げたとみなすのは、しきい値の1.3倍から、直角から約27度まで
        assertEquals("ぎ" to "き", leftward(40f to 0f, 40f to 16f * 1.3f) to leftward(40f to 0f, 40f to 20.5f))
        assertEquals("ぎ" to "こ", leftward(40f to 0f, 25f to 30f) to leftward(40f to 0f, 24.5f to 30f))
        // 曲がる前とみなすのは、しきい値から先で、傾きが半分までの所
        assertEquals("ぎ" to "こ", leftward(30f to 20f, 16f to 0f, 16f to 21f) to leftward(30f to 20f, 15.5f to 0f, 15.5f to 21f))
        assertEquals("ぎ" to "こ", leftward(40f to 20f, 40f to 41f) to leftward(40f to 20.5f, 40f to 41.5f))
    }

    @Test fun `押してからしきい値まで少しずれただけのタップは、どの向きでも元の字`() {
        for (angle in 0 until 360 step 15) for (far in 0..15 step 3) for (back in 0..1) {
            val x = (far * Math.cos(Math.toRadians(angle.toDouble()))).toInt()
            val y = (far * Math.sin(Math.toRadians(angle.toDouble()))).toInt()
            assertEquals("か", trace(x to y, x * back to y * back))
        }
    }

    @Test fun `移動がしきい値未満ならタップ`() {
        assertNull(flickDirection(0f, 0f, 20f))
        assertNull(flickDirection(19f, -19f, 20f))
    }

    @Test fun `大きく動いた軸の向きになる`() {
        assertEquals(LEFT, flickDirection(-20f, 0f, 20f))
        assertEquals(RIGHT, flickDirection(50f, 30f, 20f))
        assertEquals(UP, flickDirection(10f, -40f, 20f))
        assertEquals(DOWN, flickDirection(-30f, 31f, 20f))
    }

    @Test fun `四辺に字を出さないとき、英字と記号は続けて書く`() {
        assertEquals("か", KANA_KEYS[0][1].loneLabel())
        assertEquals("、。?!", PUNCTUATION_KEY.loneLabel())
        assertEquals(listOf("@#/_", "abc", "ABC"), listOf(LATIN_KEYS[0][0], LATIN_KEYS[0][1], LATIN_KEYS[0][1].uppercase()).map { it.loneLabel() })
        assertEquals(listOf("1", "()[]"), listOf(NUMBER_KEYS[0][0], NUMBER_KEYS[3][0]).map { it.loneLabel() })
        assertEquals(listOf("*", "0", "#"), keypadKeys(Keypad.PHONE).last().map { it.loneLabel() })
    }

    @Test fun `標準のフリック方向に五十音が並ぶ`() {
        val a = KANA_KEYS[0][0]
        assertEquals(listOf("あ", "い", "う", "え", "お"), listOf(null, LEFT, UP, RIGHT, DOWN).map(a::resolve))
        assertEquals("ん", WA_KEY.resolve(UP))
        assertEquals("ー", WA_KEY.resolve(RIGHT))
    }

    @Test fun `五十音がすべて入力できる`() {
        val keys = KANA_KEYS.flatten() + WA_KEY
        val typed = keys.flatMap { k -> listOf(null, LEFT, UP, RIGHT, DOWN).map(k::resolve) }.toSet()
        val all = "あいうえおかきくけこさしすせそたちつてとなにぬねのはひふへほまみむめもやゆよらりるれろわをん"
        assertEquals(emptyList<Char>(), all.filter { it.toString() !in typed }.toList())
    }

    @Test fun `英字の12キーで英字と数字がすべて打てる`() {
        val keys = LATIN_KEYS.flatten() + LATIN_ZERO_KEY + LATIN_PUNCTUATION_KEY
        val typed = (keys + keys.map { it.uppercase() })
            .flatMap { k -> listOf(null, LEFT, UP, RIGHT, DOWN).map(k::resolve) }.toSet()
        val all = ('a'..'z') + ('A'..'Z') + ('0'..'9') + "@.-_/:".toList()
        assertEquals(emptyList<Char>(), all.filter { it.toString() !in typed })
    }

    @Test fun `英字の12キーの数字は下フリックで電話と同じ並び`() {
        assertEquals("123456789", LATIN_KEYS.flatten().joinToString("") { it.resolve(DOWN) })
        assertEquals("0", LATIN_ZERO_KEY.resolve(DOWN))
        assertEquals("abc", listOf(null, LEFT, UP).joinToString("", transform = LATIN_KEYS[0][1]::resolve))
    }

    @Test fun `割り当てのない方向は中央の文字`() {
        assertEquals("x", FlickKey("x").resolve(LEFT))
    }

    @Test fun `スペースのスワイプは移動した分だけカーソルを動かす`() {
        val swipe = SpaceSwipe(step = 10f)
        assertEquals(0, swipe.update(9f))
        assertFalse(swipe.hasMoved)
        assertEquals(2, swipe.update(25f))
        assertEquals(0, swipe.update(26f))
        assertEquals(-3, swipe.update(-12f))
        assertTrue(swipe.hasMoved)
    }

    @Test fun `押した位置に戻っても空白にはしない`() {
        val swipe = SpaceSwipe(step = 10f)
        swipe.update(15f)
        assertEquals(-1, swipe.update(0f))
        assertTrue(swipe.hasMoved)
    }

    @Test fun `ケータイ打ちは、1秒以内に同じキーを押したときだけ次の字に替わる`() {
        var now = 0L
        val taps = MultiTap { now }
        val (a, ka) = KANA_KEYS[0]
        assertEquals(null, taps.tap(a))
        assertEquals(listOf("い", "う", "え", "お", "ぁ"), List(5) { now += 900; taps.tap(a) })
        now += 1_100
        assertEquals(null, taps.tap(a))
        assertEquals(null, taps.tap(ka))
        assertEquals(listOf("き", "く", "け", "こ", "か"), List(5) { taps.tap(ka) })
        taps.stop()
        assertEquals(null, taps.tap(ka))
        assertEquals("やゆよゃゅょ", KANA_KEYS[2][1].cycle().joinToString(""))
        assertEquals("abc2", LATIN_KEYS[0][1].cycle().joinToString(""))
    }
}
