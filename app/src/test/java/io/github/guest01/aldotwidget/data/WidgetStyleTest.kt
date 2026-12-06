package io.github.guest01.aldotwidget.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetStyleTest {

    @Test
    fun `색을 고르지 않은 위젯은 앱 테마 색을 따른다`() {
        val state = UsageState()
        assertEquals(ThemeColor.ORANGE, state.widgetColor(7, ThemeColor.ORANGE))
        assertEquals(ThemeColor.ORANGE, state.widgetColor(null, ThemeColor.ORANGE))
    }

    @Test
    fun `위젯마다 고른 색을 따로 쓴다`() {
        val state = UsageState(widgetColors = mapOf(7 to ThemeColor.PINK, 8 to ThemeColor.MINT))
        assertEquals(ThemeColor.PINK, state.widgetColor(7, ThemeColor.BLUE))
        assertEquals(ThemeColor.MINT, state.widgetColor(8, ThemeColor.BLUE))
        // 고른 적 없는 위젯은 앱 테마 색
        assertEquals(ThemeColor.BLUE, state.widgetColor(9, ThemeColor.BLUE))
    }

    @Test
    fun `불투명도는 고른 값, 없으면 100, 범위를 벗어나면 당긴다`() {
        val state = UsageState(widgetOpacities = mapOf(7 to 45, 8 to 0, 9 to 100, 10 to 140, 11 to -5))
        assertEquals(45, state.widgetOpacity(7))
        assertEquals(0, state.widgetOpacity(8))
        assertEquals(100, state.widgetOpacity(9))
        // 잘못된 값이 저장돼 있어도 위젯이 사라지지 않게 범위 안으로 당긴다
        assertEquals(100, state.widgetOpacity(10))
        assertEquals(0, state.widgetOpacity(11))
        // 지정이 없는 위젯과 위젯 번호를 모르는 미리보기
        assertEquals(DEFAULT_WIDGET_OPACITY, state.widgetOpacity(12))
        assertEquals(DEFAULT_WIDGET_OPACITY, state.widgetOpacity(null))
        assertEquals(100, DEFAULT_WIDGET_OPACITY)
    }

    @Test
    fun `불투명도를 배경 알파로 바꾼다`() {
        assertEquals(1f, opacityAlpha(100), 0f)
        assertEquals(0.45f, opacityAlpha(45), 1e-6f)
        assertEquals(0f, opacityAlpha(0), 0f)
        // 범위 밖 값도 0~1 사이로
        assertEquals(1f, opacityAlpha(200), 0f)
        assertEquals(0f, opacityAlpha(-30), 0f)
    }

    @Test
    fun `색과 불투명도는 저장했다 읽어도 그대로이고, 예전 저장 형식에는 없다`() {
        // v1.3.2까지 저장된 JSON에는 widgetColors·widgetOpacities가 없다 (v1.4.0)
        val old = """{"status":"OK","lines":[],"selectedEntrId":"E1"}"""
        val decoded = UsageStateJson.decode(old)
        assertTrue(decoded.widgetColors.isEmpty())
        assertTrue(decoded.widgetOpacities.isEmpty())
        assertEquals(ThemeColor.BLUE, decoded.widgetColor(7, ThemeColor.BLUE))
        assertEquals(100, decoded.widgetOpacity(7))

        val state = UsageState(
            status = SyncStatus.OK,
            selectedEntrId = "E1",
            widgetColors = mapOf(7 to ThemeColor.PINK, 8 to ThemeColor.SLATE),
            widgetOpacities = mapOf(7 to 0, 8 to 72),
        )
        assertEquals(state, UsageStateJson.decode(UsageStateJson.encode(state)))
    }

    @Test
    fun `위젯 색은 커스텀, 위젯 색, 앱 커스텀, 앱 테마 순서로 고른다`() {
        val appCustom = 0xFF00AABB.toInt()
        val widgetCustom = 0xFFFF8800.toInt()
        val settings = AppSettings(themeColor = ThemeColor.ORANGE, customColorArgb = appCustom)

        // 1. 위젯 커스텀 색이 가장 먼저 (day/night 모두 같은 색)
        val both = UsageState(widgetCustomColors = mapOf(7 to widgetCustom), widgetColors = mapOf(7 to ThemeColor.PINK))
        assertEquals(AccentColor(widgetCustom, widgetCustom), both.widgetAccent(7, settings))
        assertTrue(both.widgetAccent(7, settings).isCustom)

        // 2. 위젯 커스텀 색이 없으면 v1.4.0의 위젯 색
        val legacy = UsageState(widgetColors = mapOf(7 to ThemeColor.PINK))
        assertEquals(ThemeColor.PINK.toAccent(), legacy.widgetAccent(7, settings))

        // 3. 위젯 색도 없으면 앱 커스텀 색
        assertEquals(AccentColor(appCustom, appCustom), UsageState().widgetAccent(7, settings))

        // 4. 앱 커스텀 색도 없으면 앱 테마 색
        val plain = AppSettings(themeColor = ThemeColor.SLATE)
        assertEquals(ThemeColor.SLATE.toAccent(), UsageState().widgetAccent(7, plain))
        // 위젯 번호를 모르는 미리보기는 앱 색을 따른다
        assertEquals(ThemeColor.SLATE.toAccent(), UsageState(widgetCustomColors = mapOf(7 to widgetCustom)).widgetAccent(null, plain))
    }

    @Test
    fun `앱 화면 색은 앱 커스텀 색, 없으면 테마 색이다`() {
        val custom = 0xFF123456.toInt()
        assertEquals(AccentColor(custom, custom), AppSettings(customColorArgb = custom).appAccent())
        assertEquals(ThemeColor.BLUE.toAccent(), AppSettings().appAccent())
    }

    @Test
    fun `위젯 커스텀 색도 저장했다 읽어도 그대로이고 예전 저장 형식에는 없다`() {
        val old = """{"status":"OK","lines":[],"selectedEntrId":"E1"}"""
        assertTrue(UsageStateJson.decode(old).widgetCustomColors.isEmpty())

        val state = UsageState(widgetCustomColors = mapOf(7 to 0xFFFF0000.toInt(), 8 to 0xFFFFFFFF.toInt()))
        assertEquals(state, UsageStateJson.decode(UsageStateJson.encode(state)))
    }

    @Test
    fun `팔레트는 12색이고 이름과 색이 겹치지 않는다`() {
        assertEquals(12, ThemeColor.entries.size)
        // 설정·위젯 설정에서 이름으로 읽어 주므로 이름이 겹치면 어느 색인지 알 수 없다
        assertEquals(ThemeColor.entries.size, ThemeColor.entries.map { it.label }.toSet().size)
        assertEquals(ThemeColor.entries.size, ThemeColor.entries.map { it.day }.toSet().size)
        assertEquals(ThemeColor.entries.size, ThemeColor.entries.map { it.night }.toSet().size)
        assertTrue("기본 색이 팔레트에 있어야 한다", ThemeColor.DEFAULT in ThemeColor.entries)
    }

    @Test
    fun `day 색은 흰 글자가 읽히고 night 색은 어두운 바탕에서 읽힌다`() {
        for (color in ThemeColor.entries) {
            // 버튼 바탕(day) 위 흰 글자: 4.5:1 이상
            assertTrue("${color.label} day", contrast(color.day, 0xFFFFFF) >= 4.5)
            // 어두운 화면 바탕(#101318) 위 글자·막대: 4.5:1 이상
            assertTrue("${color.label} night", contrast(color.night, 0x101318) >= 4.5)
        }
    }

    /** WCAG 대비비 (1~21) */
    private fun contrast(a: Long, b: Long): Double {
        val la = luminance(a)
        val lb = luminance(b)
        val hi = maxOf(la, lb)
        val lo = minOf(la, lb)
        return (hi + 0.05) / (lo + 0.05)
    }

    private fun luminance(rgb: Long): Double {
        fun channel(value: Long): Double {
            val c = (value and 0xFF) / 255.0
            return if (c <= 0.03928) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * channel(rgb shr 16) + 0.7152 * channel(rgb shr 8) + 0.0722 * channel(rgb)
    }
}
