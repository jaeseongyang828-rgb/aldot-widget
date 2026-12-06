package io.github.guest01.aldotwidget.data

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 색 고르기 (v1.4.1): 빨·주·노·초·파·남·보 빠른 버튼과 무지개 슬라이더(0~100%).
 *
 * 화면과 위젯이 같은 색을 그리도록 계산은 안드로이드에 기대지 않고 여기에 모아 둔다.
 * 슬라이더 퍼센트는 Hue 0°~360°를 그대로 옮긴 값이다 (0% = 100% = 빨강, 25% = 90°, 50% = 180°).
 * 색은 HSV로 만들고 ARGB 정수 하나로 저장한다. 흰색(#FFFFFFFF)과 검정(#FF181B20)은
 * 무채색이라 Hue가 없어서, 슬라이더는 마지막 위치에 두고 색만 그 값으로 바꾼다.
 */

/** 무지개 슬라이더가 가리킬 수 있는 범위 (%) */
val RAINBOW_PERCENT_RANGE = 0..100

/** 흰색 버튼의 색. 위젯·앱에서 고른 그대로 그려야 해서 투명도 없는 ARGB로 둔다 */
const val WHITE_ARGB = 0xFFFFFFFF.toInt()

/** 검정 버튼의 색. 위젯의 어두운 카드(#1F242C)와도 구분되는 앱의 기본 글자색 계열 검정 */
const val BLACK_ARGB = 0xFF181B20.toInt()

/** 슬라이더로 만드는 무지개 색의 채도·밝기. 어두운 카드와 흰 카드 모두에서 막대가 보이는 값 */
private const val RAINBOW_SATURATION = 0.80f
private const val RAINBOW_VALUE = 0.88f

/** RGB 최대·최소 차이가 이 값 이하면 무채색으로 본다 (0~255 중 10, 약 4%). 검정 #181B20의 delta 8을 포함한다 */
private const val ACHROMATIC_DELTA = 10

/** 빠른 선택 버튼 9개. 이름 순서가 무지개 순서(빨→주→노→초→파→남→보)와 같다 */
enum class QuickColor(val label: String, val hue: Float?, val argb: Int) {
    RED("빨강", 0f, 0xFFE03131.toInt()),
    ORANGE("주황", 24f, 0xFFF76707.toInt()),
    YELLOW("노랑", 45f, 0xFFF2B705.toInt()),
    GREEN("초록", 131f, 0xFF2F9E44.toInt()),
    BLUE("파랑", 208f, 0xFF1C7ED6.toInt()),
    INDIGO("남색", 228f, 0xFF3B5BDB.toInt()),
    PURPLE("보라", 288f, 0xFF9C36B5.toInt()),
    WHITE("흰색", null, WHITE_ARGB),
    BLACK("검정", null, BLACK_ARGB),
    ;

    /** 슬라이더에서 이 색이 놓이는 위치(%). 무채색(흰·검정)이면 null */
    val percent: Int? get() = hue?.let(::percentForHue)

    companion object {
        /** 슬라이더 위 색 띠의 순서 (빨→주→노→초→파→남→보) */
        val rainbow: List<QuickColor> = entries.filter { it.hue != null }

        /** 저장된 색과 같은 빠른 버튼. 직접 조율한 색이면 null */
        fun match(argb: Int?): QuickColor? = argb?.let { value -> entries.firstOrNull { it.argb == value } }
    }
}

/** 퍼센트 → Hue(0°~360°) */
fun hueForPercent(percent: Int): Float = percent.coerceIn(RAINBOW_PERCENT_RANGE) / 100f * 360f

/** Hue(0°~360°) → 퍼센트. 360°는 0%로 되돌린다 (슬라이더는 0~100% 한 바퀴다) */
fun percentForHue(hue: Float): Int {
    val normalized = ((hue % 360f) + 360f) % 360f
    return (normalized / 360f * 100f).roundToInt().let { if (it >= 100) 0 else it }
}

/** 슬라이더 위치의 무지개 색. 0%와 100% 모두 빨강이다 */
fun rainbowColorArgb(percent: Int): Int =
    hsvToArgb(hueForPercent(percent), RAINBOW_SATURATION, RAINBOW_VALUE)

/**
 * 슬라이더 위 색 띠의 멈춤점 (퍼센트, ARGB). 빠른 버튼 색을 그 위치에 놓고 마지막에 빨강으로 돌아온다.
 * 0%와 100%가 모두 빨강이라 띠가 끊기지 않고 이어진다.
 */
fun rainbowStops(): List<Pair<Int, Int>> {
    val stops = QuickColor.rainbow.map { color -> (color.percent ?: 0) to color.argb }.sortedBy { it.first }
    return stops + (100 to QuickColor.RED.argb)
}

/**
 * HSV → ARGB. 안드로이드 [android.graphics.Color.HSVToColor] 대신 직접 계산해서 단위 시험으로 확인한다.
 * hue는 0°~360° 밖의 값도 받아 한 바퀴로 접는다.
 */
fun hsvToArgb(hue: Float, saturation: Float, value: Float): Int {
    val h = (((hue % 360f) + 360f) % 360f) / 60f
    val s = saturation.coerceIn(0f, 1f)
    val v = value.coerceIn(0f, 1f)
    val c = v * s
    val x = c * (1f - abs(h % 2f - 1f))
    val m = v - c
    val (r, g, b) = when (h.toInt()) {
        0 -> Triple(c, x, 0f)
        1 -> Triple(x, c, 0f)
        2 -> Triple(0f, c, x)
        3 -> Triple(0f, x, c)
        4 -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    fun channel(f: Float) = ((f + m) * 255f).roundToInt().coerceIn(0, 255)
    return (0xFF shl 24) or (channel(r) shl 16) or (channel(g) shl 8) or channel(b)
}

/**
 * ARGB의 Hue(0°~360°). 흰색·검정처럼 무채색이면 null.
 * 검정(#FF181B20)은 실제로는 아주 옅은 푸른 기가 있어(RGB 24·27·32) delta가 8이다.
 * 이런 색을 Hue가 있는 색으로 보면 검정을 골랐을 때 슬라이더가 60%로 튀므로, 살짝 어긋난 회색도 무채색으로 본다.
 */
fun argbHue(argb: Int): Float? {
    val r = (argb shr 16) and 0xFF
    val g = (argb shr 8) and 0xFF
    val b = argb and 0xFF
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val delta = max - min
    if (delta <= ACHROMATIC_DELTA) return null
    val hue = when (max) {
        r -> 60f * (((g - b).toFloat() / delta) % 6f)
        g -> 60f * ((b - r).toFloat() / delta + 2f)
        else -> 60f * ((r - g).toFloat() / delta + 4f)
    }
    return ((hue % 360f) + 360f) % 360f
}

/** 이 색이 빠른 버튼·슬라이더 어디에 있는지 (%). 무채색이면 null */
fun argbPercent(argb: Int): Int? = argbHue(argb)?.let(::percentForHue)

/**
 * 색 위에 올릴 글자색. 흰 글자와 검은 글자 중 대비가 더 큰 쪽을 고른다.
 * 흰색(#FFFFFFFF)을 골랐을 때 흰 글자가 사라지지 않게 하는 규칙이다.
 * (검정도 #FF181B20이라 순수 검정이 아니어서, 단순 휘도 문턱 대신 실제 두 색과의 대비를 비교한다)
 */
fun onColorFor(argb: Int): Int {
    val lum = relativeLuminance(argb)
    val onWhite = contrastRatio(lum, relativeLuminance(WHITE_ARGB))
    val onBlack = contrastRatio(lum, relativeLuminance(BLACK_ARGB))
    return if (onBlack >= onWhite) BLACK_ARGB else WHITE_ARGB
}

/** 두 상대 휘도의 WCAG 대비비 (1~21) */
private fun contrastRatio(a: Double, b: Double): Double =
    (maxOf(a, b) + 0.05) / (minOf(a, b) + 0.05)

/** WCAG 상대 휘도 (0~1). 투명도(알파)는 무시하고 RGB만 본다 */
fun relativeLuminance(argb: Int): Double {
    fun channel(shift: Int): Double {
        val c = ((argb shr shift) and 0xFF) / 255.0
        return if (c <= 0.03928) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
    }
    return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
}

/**
 * 설정 화면·위젯 설정에 쓸 색 이름. 빠른 버튼 색이면 그 이름, 직접 조율한 색이면 "무지개 62%".
 * [fallback]은 커스텀 색이 없을 때 쓰는 옛 테마 색 이름이다.
 */
fun colorLabel(argb: Int?, fallback: String): String {
    if (argb == null) return fallback
    QuickColor.match(argb)?.let { return it.label }
    return argbPercent(argb)?.let { "무지개 $it%" } ?: "#${"%08X".format(argb)}"
}
