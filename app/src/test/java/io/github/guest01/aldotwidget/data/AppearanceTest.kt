package io.github.guest01.aldotwidget.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class AppearanceTest {

    @Test
    fun `슬라이더 퍼센트와 Hue는 서로를 되돌린다`() {
        assertEquals(0f, hueForPercent(0), 0f)
        assertEquals(90f, hueForPercent(25), 0.001f)
        assertEquals(180f, hueForPercent(50), 0.001f)
        assertEquals(360f, hueForPercent(100), 0f)
        for (percent in 0..99) {
            assertEquals("$percent%", percent, percentForHue(hueForPercent(percent)))
        }
        // 360°는 0%와 같은 자리다 (한 바퀴)
        assertEquals(0, percentForHue(360f))
        // 범위 밖 값은 0~100으로 당긴다
        assertEquals(0f, hueForPercent(-10), 0f)
        assertEquals(360f, hueForPercent(140), 0f)
    }

    @Test
    fun `슬라이더 색은 0과 100이 같은 빨강이고 중간은 그 Hue를 따른다`() {
        assertEquals(rainbowColorArgb(0), rainbowColorArgb(100))
        assertEquals(0f, argbHue(rainbowColorArgb(0))!!, 2f)
        // 25% = 90° (노랑-초록 사이), 50% = 180° (청록)
        assertEquals(90f, argbHue(rainbowColorArgb(25))!!, 2f)
        assertEquals(180f, argbHue(rainbowColorArgb(50))!!, 2f)
        assertEquals(270f, argbHue(rainbowColorArgb(75))!!, 2f)
        // 만든 색은 모두 불투명하다
        for (percent in 0..100 step 5) {
            assertEquals(0xFF, (rainbowColorArgb(percent) ushr 24) and 0xFF)
        }
    }

    @Test
    fun `빠른 버튼 아홉 개는 이름과 색이 겹치지 않고 무지개 순서다`() {
        assertEquals(9, QuickColor.entries.size)
        assertEquals(QuickColor.entries.size, QuickColor.entries.map { it.label }.toSet().size)
        assertEquals(QuickColor.entries.size, QuickColor.entries.map { it.argb }.toSet().size)
        // 빨·주·노·초·파·남·보 순서로 Hue가 커진다 (흰·검정은 Hue가 없다)
        val hues = QuickColor.rainbow.map { it.hue!! }
        assertEquals(listOf(0f, 24f, 45f, 131f, 208f, 228f, 288f), hues)
        // 슬라이더 위치도 그 순서대로다
        val percents = QuickColor.rainbow.map { it.percent!! }
        assertEquals(percents.sorted(), percents)
        assertTrue(QuickColor.rainbow.all { it.percent != null })
        assertNull(QuickColor.WHITE.percent)
        assertNull(QuickColor.BLACK.percent)
    }

    @Test
    fun `흰색과 검정은 고른 그대로이고 Hue가 없다`() {
        assertEquals(QuickColor.WHITE.argb, 0xFFFFFFFF.toInt())
        assertEquals(QuickColor.BLACK.argb, 0xFF181B20.toInt())
        assertNull(argbHue(WHITE_ARGB))
        assertNull(argbHue(BLACK_ARGB))
        assertNull(argbPercent(WHITE_ARGB))
        // 저장된 색 이름도 그대로다
        assertEquals("흰색", colorLabel(WHITE_ARGB, "파랑"))
        assertEquals("검정", colorLabel(BLACK_ARGB, "파랑"))
        assertEquals("빨강", colorLabel(QuickColor.RED.argb, "파랑"))
        assertEquals("무지개 62%", colorLabel(rainbowColorArgb(62), "파랑"))
        assertEquals("파랑", colorLabel(null, "파랑"))
    }

    @Test
    fun `색 위 글자는 휘도에 따라 흰색이나 검정을 고른다`() {
        // 흰색 위에는 검정 글자, 검정 위에는 흰 글자
        assertEquals(BLACK_ARGB, onColorFor(WHITE_ARGB))
        assertEquals(WHITE_ARGB, onColorFor(BLACK_ARGB))
        // 밝은 노랑은 검정
        assertEquals(BLACK_ARGB, onColorFor(QuickColor.YELLOW.argb))
        // 흰 글자로 읽히는 기본 파랑도 그대로 (기존 화면과 같다)
        assertEquals(WHITE_ARGB, onColorFor(0xFF1B64DA.toInt()))
        // 어떤 색이든 흰/검정 중 대비가 더 큰 쪽을 고른다
        for (quick in QuickColor.entries) {
            val ink = onColorFor(quick.argb)
            val other = if (ink == WHITE_ARGB) BLACK_ARGB else WHITE_ARGB
            assertTrue(
                "${quick.label}: ${contrast(quick.argb, ink)} < ${contrast(quick.argb, other)}",
                contrast(quick.argb, ink) >= contrast(quick.argb, other),
            )
            // 휘도는 0~1
            val lum = relativeLuminance(quick.argb)
            assertTrue("${quick.label} $lum", lum in 0.0..1.0)
        }
    }

    @Test
    fun `무지개 띠는 빠른 색 위치를 지나며 끝에서 빨강으로 돌아온다`() {
        val stops = rainbowStops()
        assertEquals(0, stops.first().first)
        assertEquals(100, stops.last().first)
        assertEquals(QuickColor.RED.argb, stops.first().second)
        assertEquals(QuickColor.RED.argb, stops.last().second)
        // 위치가 커지는 순서이고, 중간에 빠른 버튼 색들이 모두 들어 있다
        assertEquals(stops.map { it.first }.sorted(), stops.map { it.first })
        val colors = stops.map { it.second }.toSet()
        assertTrue(QuickColor.rainbow.all { it.argb in colors })
        // 멈춤점 사이 간격이 1% 이상이어야 그라데이션이 겹치지 않는다
        for (i in 1 until stops.size) assertTrue(stops[i].first - stops[i - 1].first >= 1)
    }

    /** WCAG 대비비 (1~21) */
    private fun contrast(a: Int, b: Int): Double {
        val la = relativeLuminance(a)
        val lb = relativeLuminance(b)
        val hi = maxOf(la, lb)
        val lo = minOf(la, lb)
        return (hi + 0.05) / (lo + 0.05)
    }

    @Test
    fun `HSV 계산은 기본 색을 정확히 만든다`() {
        assertEquals(0xFFFF0000.toInt(), hsvToArgb(0f, 1f, 1f))
        assertEquals(0xFF00FF00.toInt(), hsvToArgb(120f, 1f, 1f))
        assertEquals(0xFF0000FF.toInt(), hsvToArgb(240f, 1f, 1f))
        assertEquals(WHITE_ARGB, hsvToArgb(0f, 0f, 1f))
        // 검정은 채도와 상관없이 검정이다
        assertEquals(0xFF000000.toInt(), hsvToArgb(200f, 0f, 0f))
        // 채도가 0이면 Hue가 없다 (무채색)
        assertNull(argbHue(hsvToArgb(37f, 0f, 1f)))
        // 360°는 0°와 같다
        assertEquals(hsvToArgb(0f, 0.8f, 0.9f), hsvToArgb(360f, 0.8f, 0.9f))
        assertTrue(abs(argbHue(hsvToArgb(300f, 0.8f, 0.9f))!! - 300f) < 1f)
    }
}
